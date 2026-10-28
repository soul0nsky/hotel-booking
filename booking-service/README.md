# booking-service — Booking Service

Пользователи, регистрация и вход, выпуск JWT, бронирования. Создание брони — сага с вызовами
Hotel через OpenFeign под защитой Resilience4J ([docs/saga.md](../docs/saga.md)); отмена брони и
фоновое восстановление (reaper) снимают блокировки в Hotel.

- **Порт:** 8082. Регистрируется в Eureka как `booking-service`.
- **БД:** H2 in-memory `jdbc:h2:mem:booking`, таблицы `users`, `bookings`
  ([docs/database.md](../docs/database.md#booking-booking-service)).
- **Эндпойнты:** `/api/auth/**`, `/api/users/**`, `/api/bookings/**` — таблица в
  [README](../README.md#booking-service-порт-8082).

## Пакеты (`ru.mifi.hotelbooking.booking`)

| Пакет | Ключевые классы |
|---|---|
| `controller` | `AuthController` (`/api/auth/register`, `/login`), `UserController` (ADMIN), `BookingController` (USER, ADMIN) |
| `service.impl` — сага | `BookingServiceImpl` (создание: повтор `requestId` → 200, иначе PENDING и сага; отмена), `BookingSaga` (оркестратор: confirm, автоподбор до 3 номеров, компенсация; транзакций не открывает), `BookingSteps` (шаги в БД, каждый — своя транзакция, условные переходы из PENDING), `ReservationReleaser` (release и `hotel_released`), `BookingReaper` (раз в 30 с), `BookingMdc` (`bookingId`, `requestId` в MDC) |
| `service`, `service.impl` | `AuthServiceImpl` (BCrypt, одинаковый 401 на неизвестный логин и неверный пароль), `JwtService` (токен RS256: `iss`, `sub`, `uid`, `roles`, срок 1 ч), `UserServiceImpl`, `BookingQueryServiceImpl` (только свои брони), `SortWhitelist` |
| `client` | `HotelClient` (`@FeignClient(name = "hotel-service")`: confirm, release, recommend), `HotelClientAdapter` / `HotelClientAdapterImpl` (`@Retry` + `@CircuitBreaker`, instances `hotel` и `hotelRelease`), `HotelErrorMapper` (ответы Hotel → доменные исключения) |
| `security` | `ServiceTokenProvider` (сервисный JWT `roles = [SERVICE]`, 5 мин, перевыпуск за 30 с), `AuthenticatedUser` + `AuthenticatedUserArgumentResolver` (единственное место чтения `uid` из токена), `SecurityErrorHandler` (401/403 в `ErrorDto`) |
| `config` | `SecurityConfig`, `JwtConfig` + `JwtProperties` (ключи и срок токена), `HotelFeignConfig` (интерцептор с сервисным токеном только для клиента Hotel), `FeignConfig`, `ResilienceLoggingConfig` (WARN на ретраи и смену состояния breaker), `OpenApiConfig`, `PasswordEncoderConfig`, `ClockConfig` |
| `entity`, `repository` | `User`, `Booking`, `Role`, `BookingStatus`; `TimestampListener` (`createdAt`/`updatedAt` от бина `Clock`) |
| `validation` | `@MaxUtf8Bytes(72)` — пароль не длиннее 72 байт UTF-8 (предел BCrypt) |
| `exception` | `GlobalExceptionHandler`, `ErrorCode`, `RoomConflictException`, `HotelClientException`, `HotelUnavailableException` |

## Конфигурация (`src/main/resources/application.yml`)

| Свойство | Значение | Зачем |
|---|---|---|
| `hotelbooking.security.jwt.private-key-location` | `classpath:keys/dev-private.pem` | **dev-ключ** подписи токенов, только для учебного стенда ([ADR-002](../docs/adr/ADR-002-jwt-rsa.md)) |
| `hotelbooking.security.jwt.issuer` / `ttl` | `booking-service` / `1h` | `iss` и срок токена пользователя |
| `spring.security.oauth2.resourceserver.jwt.public-key-location` | `classpath:keys/public.pem` | Booking сам проверяет свои токены |
| `spring.cloud.openfeign.client.config.hotel-service` | `connect-timeout: 1000`, `read-timeout: 2000` | тайм-ауты вызовов Hotel, мс |
| `resilience4j.retry.instances.hotel`, `hotelRelease` | 3 попытки, 200 мс, backoff ×2 | ретраи только на `HotelUnavailableException` |
| `resilience4j.circuitbreaker.instances.hotel` | окно 10, минимум 5, порог 50 %, OPEN 10 с | release (`hotelRelease`) без breaker |
| `booking.reaper.enabled` | включение reaper | в тестах `false` |
| `management.endpoints.web.exposure.include` | `health,info,circuitbreakers,retries` | состояние Retry и CircuitBreaker — только ADMIN |
| `logging.pattern.level` | `%5p [${spring.application.name:},%X{traceId:-},%X{spanId:-},%X{bookingId:-}]` | четвёртое поле — `bookingId` саги из MDC ([ADR-008](../docs/adr/ADR-008-tracing-logging.md)) |
| `spring.datasource.url`, `spring.flyway.locations`, `spring.profiles.default: demo` | | БД, миграции, сиды |

## Запуск и проверка отдельно

`mvn -pl booking-service spring-boot:run` или `java -jar booking-service/target/booking-service-0.0.1-SNAPSHOT.jar`.
Вход, пользователи и чтение броней работают без Hotel и Eureka:

```bash
login() { curl -s -X POST localhost:8082/api/auth/login -H 'Content-Type: application/json' \
  -d "{\"username\":\"$1\",\"password\":\"$2\"}" | jq -r .accessToken; }
TOKEN=$(login user1 user12345); ADMIN_TOKEN=$(login admin admin12345)
curl -s localhost:8082/api/bookings -H "Authorization: Bearer $TOKEN" | jq '[.content[].id]'
curl -s localhost:8082/actuator/circuitbreakers -H "Authorization: Bearer $ADMIN_TOKEN" | jq .circuitBreakers.hotel.state
```

`/actuator/circuitbreakers` и `/actuator/retries` — только ADMIN: с токеном USER — 403, без токена — 401.

Создание брони и рекомендации требуют Hotel, зарегистрированного в Eureka; без него —
503 `HOTEL_UNAVAILABLE`. Swagger UI сервиса: `http://localhost:8082/swagger-ui.html`.

Тесты: `mvn -pl booking-service verify` — web-слой (`*ControllerTest`), unit сервисов
(`AuthServiceImplTest`, `JwtServiceTest`, `ServiceTokenProviderTest`, …), интеграционные на H2
(`AuthApiIntegrationTest`, `UserAndBookingApiIntegrationTest`), `HotelClientAdapterWireMockTest`
(Hotel на WireMock: 500 и тайм-аут → 3 попытки, `ROOM_BUSY` ретраится, 409 и 404 без ретраев,
breaker открывается и не учитывает 409, release проходит при открытом breaker), `DemoSeedTest`.
