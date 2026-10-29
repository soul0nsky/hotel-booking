# hotel-service — Hotel Management Service

Отели и номера (CRUD), поиск свободных номеров по датам, рекомендации номеров по равномерности
загрузки, статистика загрузки и внутренние шаги саги бронирования: временная блокировка номера на
даты (`confirm-availability`) и её снятие (`release`). Источник истины о занятости номеров
([ADR-004](../docs/adr/ADR-004-reservations-saga.md)).

- **Порт:** 8081. Регистрируется в Eureka как `hotel-service`.
- **БД:** H2 in-memory `jdbc:h2:mem:hotel`, таблицы `hotels`, `rooms`, `room_reservations`
  ([docs/database.md](../docs/database.md#hotel-hotel-service)).
- **Эндпойнты:** `/api/hotels/**`, `/api/rooms/**` — таблица в [README](../README.md#hotel-management-service-порт-8081).

## Пакеты (`ru.mifi.hotelbooking.hotel`)

| Пакет | Ключевые классы |
|---|---|
| `controller` | `HotelController`, `RoomController` (CRUD, поиск, `/recommend`), `HotelStatsController` (`/stats`), `ReservationController` (INTERNAL, только `hasRole('SERVICE')`) |
| `service`, `service.impl` | `HotelServiceImpl`, `RoomServiceImpl`, `StatsServiceImpl` (агрегаты SQL), `ReservationServiceImpl` + `ReservationTransactions` (confirm/release; повтор после нарушения UNIQUE — в новой транзакции, распознаёт `ConstraintViolations`), `RequestGuards` (проверки дат и сортировки) |
| `repository` | `RoomRepository.findLockedById` — `@Lock(PESSIMISTIC_WRITE)` строки номера; `HotelRepository`, `RoomReservationRepository` (поиск пересечений, агрегаты статистики) |
| `entity` | `Hotel`, `Room`, `RoomReservation`, `ReservationStatus` (`ACTIVE`/`RELEASED`) |
| `dto`, `mapper` | record-ы запросов и ответов (`RoomResponse`, `HotelStatsResponse`, …), MapStruct-мапперы |
| `config` | `SecurityConfig` (Resource Server, `@EnableMethodSecurity`), `OpenApiConfig` (схема `bearerAuth`), `ClockConfig` |
| `security` | `SecurityErrorHandler` (401/403 в `ErrorDto`) |
| `validation` | `@EndDateAfterStartDate` и его валидатор, `DateRange` |
| `exception` | `GlobalExceptionHandler` (все ошибки → `ErrorDto`; блокировка не получена → 503 `ROOM_BUSY` + `Retry-After: 1`), `ErrorDtos` (сборка тела ошибки), `ErrorCode` |

## Конфигурация (`src/main/resources/application.yml`)

| Свойство | Значение | Зачем |
|---|---|---|
| `spring.datasource.url` | `jdbc:h2:mem:hotel;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=1000` | ожидание блокировки номера ≤ 1 с — меньше read-timeout Booking (2 с) |
| `spring.jpa.hibernate.ddl-auto` | `validate` | схему создаёт Flyway |
| `spring.flyway.locations` | `classpath:db/migration` (+ `classpath:db/seed` в профиле `demo`) | схема и демо-данные |
| `spring.profiles.default` | `demo` | сиды при обычном запуске |
| `spring.data.web.pageable.max-page-size` | `100` | `size` больше 100 обрезается |
| `spring.security.oauth2.resourceserver.jwt.public-key-location` | `classpath:keys/public.pem` | проверка JWT; `hotelbooking.security.jwt.issuer: booking-service` |
| `server.forward-headers-strategy` | `framework` | учитывать `X-Forwarded-*` от Gateway |
| `management.endpoints.web.exposure.include` | `health,info` | открытые без токена `/actuator/health`, `/actuator/info` |
| `logging.level.org.springframework.web.servlet.DispatcherServlet` | `DEBUG` в профиле `demo` | строка на каждый запрос с traceId; в остальных профилях не включается |

## Запуск и проверка отдельно

`mvn -pl hotel-service spring-boot:run` или `java -jar hotel-service/target/hotel-service-0.0.1-SNAPSHOT.jar`.
Без Eureka сервис работает (только пишет в лог ошибки регистрации). Токен для прямых вызовов
выпускает Booking: `POST localhost:8082/api/auth/login` (нужен запущенный Booking); через Gateway
не нужен.

```bash
TOKEN=$(curl -s -X POST localhost:8082/api/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"admin12345"}' | jq -r .accessToken)
curl -s "localhost:8081/api/rooms?hotelId=1" -H "Authorization: Bearer $TOKEN" | jq '.content[].number'
```

Swagger UI сервиса: `http://localhost:8081/swagger-ui.html`.

Тесты: `mvn -pl hotel-service verify` — web-слой (`*ControllerTest`: роли, 401/403, валидация),
unit сервисов, интеграционные на H2 (`ReservationIntegrationTest`: 10 параллельных confirm → одна
ACTIVE и 9 × 409, повтор ключа, release до confirm, `ROOM_BUSY`; `RoomSearchIntegrationTest`,
`StatsIntegrationTest`, `HotelRoomLifecycleIntegrationTest`), `DemoSeedIntegrationTest`
(инвариант сидов `times_booked` = число ACTIVE).
