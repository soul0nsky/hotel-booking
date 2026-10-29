# gateway — API Gateway

Единая точка входа: Spring Cloud Gateway (реактивный, `spring-cloud-starter-gateway-server-webflux`).
Проверяет JWT до маршрутизации, проксирует запросы в сервисы по именам из Eureka, закрывает
внутренние шаги саги Hotel, ставит `X-Trace-Id` на каждый ответ и собирает Swagger UI обоих
сервисов на одной странице.

**Порт:** 8080. **Пакет:** `ru.mifi.hotelbooking.gateway`.

## Маршруты

| Путь | Куда |
|---|---|
| `/api/auth/**`, `/api/users/**`, `/api/bookings/**` | `lb://booking-service` |
| `/api/hotels/**`, `/api/rooms/**` | `lb://hotel-service` |
| `/hotel-service/v3/api-docs`, `/booking-service/v3/api-docs` | спецификации OpenAPI сервисов (`RewritePath` на `/v3/api-docs`) |
| `/api/rooms/{id}/confirm-availability`, `/api/rooms/{id}/release` | **404** — снаружи не существуют |

Пути API не переписываются: на Gateway и в сервисе они одинаковы ([ADR-001](../docs/adr/ADR-001-rest-paths.md)).

## Ключевые классы

| Класс | Что делает |
|---|---|
| `config.SecurityConfig` | реактивный OAuth2 Resource Server: подпись RS256 публичным ключом, срок, `iss = booking-service` (`JwtIssuerValidator`); без токена открыты `POST /api/auth/register` и `/api/auth/login`, health, info, Swagger UI и спецификации; остальное — только с валидным токеном. Роли не проверяет — это делают сервисы |
| `filter.TraceIdWebFilter` | `WebFilter` с порядком −102 (раньше Security, −100): заголовок `X-Trace-Id` на каждом ответе, включая 401 и 404 без маршрута |
| `filter.AccessLogWebFilter` | `WebFilter` с порядком −101 (после `TraceIdWebFilter`, раньше Security): строка access-лога `МЕТОД путь -> статус` с traceId на каждый ответ, включая 401 от Security |
| `filter.InternalPathBlockFilter` | `GlobalFilter`: после нормализации пути (декодирование, регистр, `/./`, `/../`, `;параметры`, конечный слэш) запросы к `confirm-availability` и `release` → 404 |
| `exception.GatewayErrorWebExceptionHandler` | ошибки маршрутизации в `ErrorDto`: 404 `NOT_FOUND`, 503 `SERVICE_UNAVAILABLE` (нет инстанса в Eureka), 500 |
| `exception.ErrorDtoAuthenticationEntryPoint` | 401 (`WWW-Authenticate: Bearer`) в формате `ErrorDto`; 403 Gateway не отдаёт — ролей не проверяет |
| `exception.FirewallRejectedHandler` | запрос, отвергнутый firewall Spring Security (например, `//` в пути), → 400 `ErrorDto` |

## Конфигурация (`src/main/resources/application.yml`)

| Свойство | Зачем |
|---|---|
| `spring.cloud.gateway.server.webflux.routes` | маршруты из таблицы выше |
| `spring.security.oauth2.resourceserver.jwt.public-key-location: classpath:keys/public.pem` | публичный ключ проверки JWT (копия ключа Booking) |
| `hotelbooking.security.jwt.issuer: booking-service` | ожидаемый `iss` |
| `springdoc.swagger-ui.urls` | список спецификаций в выпадающем меню Swagger UI |
| `spring.reactor.context-propagation: auto` | traceId в MDC реактивных цепочек ([ADR-008](../docs/adr/ADR-008-tracing-logging.md)) |
| `management.tracing.sampling.probability: 1.0`, `logging.pattern.level` | трассировка каждого запроса, `[gateway,traceId,spanId]` в логе |
| `spring.profiles.default: demo` | в профиле `demo` DEBUG `RoutePredicateHandlerMapping`: строка `Route matched` с traceId |
| `eureka.client.service-url.defaultZone` | адрес Eureka |

## Запуск и проверка

`mvn -pl gateway spring-boot:run` или `java -jar gateway/target/gateway-0.0.1-SNAPSHOT.jar`.

`curl localhost:8080/actuator/health` → `{"status":"UP"}`; `curl -i localhost:8080/api/hotels` → 401
с заголовками `WWW-Authenticate: Bearer` и `X-Trace-Id`; Swagger UI — `http://localhost:8080/swagger-ui.html`.
Для проксирования нужны Eureka и сервисы; первые ~30–60 с после старта, пока не получен реестр,
API отвечает 503 `SERVICE_UNAVAILABLE`.

Тесты (`mvn -pl gateway verify`, без Eureka и сервисов — `WebTestClient` на случайном порту):
`SecurityConfigTest` (401/открытые пути), `InternalPathBlockTest` и `InternalPathBlockFilterTest`
(варианты написания INTERNAL-путей), `GatewayErrorResponseTest`, `GatewayErrorWebExceptionHandlerTest`
(`ErrorDto`, `X-Trace-Id`), `ApiDocsAggregationTest` (Swagger UI), `PublicKeyFingerprintTest`
(копия публичного ключа совпадает с эталоном).
