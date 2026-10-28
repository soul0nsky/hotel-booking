# Ревью T-013 — `feat/booking-auth` @ fbc7f81aea22f60b7bb5fe5c52f926854ca42539

База: `origin/feat/wave1` @ a638a81 (merge-base совпадает). Коммиты: `e40e799` (ErrorDto для 401/403,
401 удалённому пользователю, открытые пути документации), `fbc7f81` (настоящие register/login, удаление спайка).

## Итог
Сливать после правок: блокеров нет, все критерии T-013 выполнены, но тест одинаковых 401 падает после слияния с T-005 (F1, правка в одну строку). Модификация/удаление `SpikeController` против `feat/feign-resilience` (см. «Совместимость») решает оркестратор.

## Сборка
- JDK: в контейнере был только 21. Поставил `openjdk-17-jdk-headless` (17.0.20.1) через apt, сборка шла с
  `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64`; Maven 3.9.11.
- `mvn -q clean verify` (корень) → **EXIT=0**. Тестов: eureka-server 1, gateway 38, hotel-service 102,
  booking-service 120; ни одного падения, ошибки или пропуска.
- `mvn -q -pl booking-service -am clean verify` → **EXIT=0**, booking-service 120/0/0.
- `mvn -q spotless:check` → **EXIT=0** (без правок).
- Последние 15 строк вывода `mvn -q clean verify` (с `-q` печатаются только логи Spring из тестов):

```
  .   ____          _            __ _ _
 /\\ / ___'_ __ _ _(_)_ __  __ _ \ \ \ \
( ( )\___ | '_ | '_| | '_ \/ _` | \ \ \ \
 \\/  ___)| |_)| | | | | || (_| |  ) ) ) )
  '  |____| .__|_| |_|_| |_\__, | / / / /
 =========|_|==============|___/=/_/_/_/

 :: Spring Boot ::               (v3.5.16)

2026-10-28T18:57:33.612Z  INFO 1200 --- [booking-service] [main] r.m.h.b.controller.AuthControllerTest : Starting AuthControllerTest using Java 17.0.20.1 ...
2026-10-28T18:57:33.612Z  INFO 1200 --- [booking-service] [main] r.m.h.b.controller.AuthControllerTest : The following 1 profile is active: "test"
2026-10-28T18:57:34.161Z  INFO 1200 --- [booking-service] [main] o.s.b.t.m.w.SpringBootMockServletContext : Initializing Spring TestDispatcherServlet ''
2026-10-28T18:57:34.161Z  INFO 1200 --- [booking-service] [main] o.s.t.web.servlet.TestDispatcherServlet : Initializing Servlet ''
2026-10-28T18:57:34.162Z  INFO 1200 --- [booking-service] [main] o.s.t.web.servlet.TestDispatcherServlet : Completed initialization in 1 ms
2026-10-28T18:57:34.175Z  INFO 1200 --- [booking-service] [main] r.m.h.b.controller.AuthControllerTest : Started AuthControllerTest in 0.608 seconds
EXIT=0
```

Поведение без готовых тестов проверял временным `@SpringBootTest` (`ReviewProbeTest`, профиль `test`, прод-`SecurityConfig`).
После запуска файл удалён, в коммит он не попал. Ниже он называется «зонд».

## Критерии приёмки
| № | Критерий | Статус | Доказательство |
|---|---|---|---|
| A1 | `mvn -q -pl booking-service -am clean verify` зелёный | выполнен | EXIT=0 под JDK 17, 120 тестов booking без падений |
| A2 | демо-сиды: `admin`/`admin12345` → `roles=["ADMIN"]`, `uid=1` | выполнен | `DemoSeedTest.login_seedAdmin_returnsAdminTokenWithUid1` (профиль demo, токен декодируется `JwtDecoder`); сид `V100__demo_data.sql:4` |
| 1 | Удалить `SpikeAuthService` и спайк-пользователей; `AuthController` → `AuthService` (интерфейс + impl) | выполнен | `SpikeAuthService.java` и `TokenResponse.java` удалены; `service/AuthService.java`, `service/impl/AuthServiceImpl.java`; контроллер зависит только от `AuthService` |
| 1a | register: роль USER, 201 `AuthResponse` без `Location`, 409 `USERNAME_TAKEN` | выполнен | `AuthServiceImpl.java:51-56` (`CreateUserRequest(..., Role.USER)`); `AuthApiIntegrationTest.register_valid_returns201AndTokenWithDbClaims` (`header().doesNotExist(LOCATION)`, роль USER, хэш `$2a$10$`); `register_duplicateUsername_returns409` |
| 1b | login: одинаковый 401 `INVALID_CREDENTIALS`, dummy `matches` при неизвестном логине | выполнен | `AuthServiceImpl.java:60-69`, хэш-заглушка создаётся в конструкторе тем же encoder; `AuthServiceImplTest.login_unknownUser_runsDummyMatchAndThrowsInvalidCredentials` (`verify(passwordEncoder).matches(.., DUMMY_HASH)`); `AuthApiIntegrationTest.login_wrongPasswordAndUnknownUser_returnIdentical401`. Зонд: 5 входов с неверным паролем ≈ 88 мс на запрос, с неизвестным логином ≈ 86 мс |
| 1c | DTO `RegisterRequest`/`LoginRequest` по контракту, `@MaxUtf8Bytes(72)` | выполнен | `RegisterRequest.java:8-10`, `LoginRequest.java:6` совпадают с `api-booking.md` построчно; `AuthControllerTest.register_passwordOver72Bytes_returns400`; зонд: 74 байта на register → 400 `password`; >72 байт на login (и для известного, и для неизвестного логина) → 401, не 500 |
| 2 | Claims `sub`, `uid` = id из БД, `roles=[role]`, `iss`, `exp = iat+3600` через `JwtService` | выполнен | `AuthServiceImpl.java:72-75` → `JwtService.issue`; `AuthApiIntegrationTest.java:76-81` декодирует токен и сверяет `uid` с `stored.getId()` и `exp = iat + 3600` |
| 3 | `AuthenticationEntryPoint` 401 `UNAUTHORIZED` + `WWW-Authenticate: Bearer`, `AccessDeniedHandler` 403 `FORBIDDEN` в `ErrorDto` | выполнен | `SecurityErrorHandler.java`, подключён в `exceptionHandling` и `oauth2ResourceServer` (`SecurityConfig.java:60-66`); `SecurityConfigTest.getUsers_noToken_returns401ErrorDto`, `getBookings_tamperedSignature_returns401`, `getBookings_foreignIssuer_returns401`; зонд: просроченный токен и `Bearer abc` → 401 `ErrorDto` + `WWW-Authenticate: Bearer` |
| 3a | пользователь из `uid` не найден → 401, в одном месте (резолвер) | выполнен (см. F2) | `AuthenticatedUserArgumentResolver.java:51-53`; `AuthApiIntegrationTest.getBookings_tokenOfDeletedUser_returns401` |
| 4 | Убрать `GET /api/bookings/ping`, проверить тесты Gateway | выполнен | `SpikeController.java` удалён. В Gateway путь встречается только как строка маршрута: `InternalPathBlockTest.java:107` ждёт 503 без инстансов, `InternalPathBlockFilterTest.java:52`. В Booking он не попадает, gateway 38/38 зелёные. Но см. «Совместимость»: T-005 этот контроллер расширяет |
| 5 | Тесты: register→201+claims; 409; login 200; одинаковые 401; без токена `/api/users` 401; USER `/api/users` 403; удалённый пользователь 401; register→login→GET `/api/bookings` | выполнен | все восемь сценариев есть: `AuthApiIntegrationTest` (7 тестов) и `SecurityConfigTest` (8 тестов) |
| R1 | Открыты `/v3/api-docs/**`, `/swagger-ui/**`, `/swagger-ui.html`, `/actuator/health/**`, `/actuator/info`; тест `GET /v3/api-docs` без токена → 200 | выполнен | `SecurityConfig.java:49-57`; `SecurityConfigTest.apiDocs_noToken_returns200`, `swaggerUi_noToken_isNotUnauthorized`. Зонд: `/swagger-ui/index.html` → 200, `/v3/api-docs/swagger-config` → 200. Про `/actuator/*` → 404 см. F5 |
| R2 | `server.forward-headers-strategy: framework` | выполнен | `application.yml:3`. Зонд: `POST /api/users` с `X-Forwarded-Host: gateway.example`, `X-Forwarded-Port: 8080` → `Location: http://gateway.example:8080/api/users/1` |
| R3 | Один `@SpringBootTest` без `TestSecurityConfig`: USER → ADMIN-метод 403 `ErrorDto`, без токена 401 | выполнен | `SecurityConfigTest` импортирует только прод-конфиг; `getUsers_userToken_returns403ErrorDto` (настоящий токен с `/register`), `getUsers_noToken_returns401ErrorDto` |
| R4 | Тесты с настоящими токенами без фиксированного `Clock` в прошлом | выполнен | `AuthApiIntegrationTest`, `SecurityConfigTest`, `DemoSeedTest` не импортируют `FixedClockConfig`; `TestSecurityConfig` (фиксированные часы) остался только в `@WebMvcTest`, где токены — post-processor `jwt()` |

## Findings
| № | Место (файл:строка) | Утверждение / ожидание (источник) | Факт | Критичность (блокирует / портит / косметика) | Как исправить |
|---|---|---|---|---|---|
| F1 | `booking-service/src/test/java/ru/mifi/hotelbooking/booking/integration/AuthApiIntegrationTest.java:203-207` | Тест «одинаковые 401 и тело» не должен зависеть от окружения (testing-conventions, «Независимость от окружения»). `traceId` в `ErrorDto` у каждого запроса свой (errors.md, security.md ADR-008) | `bodyWithoutTimestamp` удаляет только `timestamp`. Пока в ветке нет Micrometer Tracing, `traceId` = null и тест зелёный. После пробного слияния с `feat/feign-resilience` (там `micrometer-tracing-bridge-brave`) тест падает: `expected ... "traceId":"6ae246197dd58b29..." but was ... "traceId":"6ae246191d378316..."` | портит (после слияния волны 2 CI красный) | удалять из обоих тел и `traceId` (`body.remove("traceId")`) или сравнивать только `status`, `error`, `message`, `path` |
| F2 | `booking-service/src/main/java/ru/mifi/hotelbooking/booking/security/AuthenticatedUserArgumentResolver.java:51` | errors.md, строка 401 `UNAUTHORIZED`: «booking — пользователь из `uid` токена удалён». Строка общая для сервиса, а не только для `/api/bookings` | Проверка срабатывает только там, где у метода есть параметр `AuthenticatedUser` (`BookingController`). Зонд: ADMIN-токен с `uid=999999` (такого пользователя нет) на `GET /api/users` → **200** со списком пользователей. Удалённый ADMIN сохраняет права до часа. Тикет прямо требует проверку «в одном месте (резолвер)», так что это расхождение тикета с errors.md, не ошибка исполнителя | портит (безопасность, окно ≤ 1 ч) | решение оркестратора: либо уточнить в контракте, что 401 удалённому пользователю действует только на эндпойнтах с текущим пользователем, либо перенести проверку в конвертер аутентификации JWT (`jwtAuthenticationConverter` → `existsById`). Это по-прежнему одно место, но оно покрывает и `/api/users/**` |
| F3 | `booking-service/src/main/java/ru/mifi/hotelbooking/booking/exception/UnauthorizedException.java:12`, `GlobalExceptionHandler` | errors.md: заголовок `WWW-Authenticate: Bearer` указан только у `UNAUTHORIZED`. RFC 9110 §15.5.2 требует `WWW-Authenticate` в **любом** ответе 401 | Зонд: 401 `INVALID_CREDENTIALS` на `/api/auth/login` уходит без `WWW-Authenticate`. Букву контракта ветка соблюдает | косметика (противоречие контракта и RFC) | в отчёт оркестратору: либо оставить как есть (схема Bearer к входу не относится), либо добавить заголовок в контракт для `INVALID_CREDENTIALS` |
| F4 | `booking-service/src/main/java/ru/mifi/hotelbooking/booking/config/SecurityConfig.java:49,58` | errors.md: 405 `METHOD_NOT_ALLOWED`, если путь не поддерживает метод | Зонд: анонимный `GET /api/auth/login` → 401 `UNAUTHORIZED` (+`WWW-Authenticate`), а не 405: открыт только `POST`, всё остальное — `authenticated()`. С токеном ответ 405. Это согласовано с security.md (открыт именно `POST`) | косметика | оставить или открыть `/api/auth/register`, `/api/auth/login` для всех методов (тогда MVC ответит 405). В отчёт как неоднозначность контракта |
| F5 | `booking-service/pom.xml` (не тронут), `SecurityConfig.java:52-53` | security.md «Открытые пути» и ред. 28.10: `/actuator/health/**` и `/actuator/info` открыты без токена | Пути открыты, но в Booking нет `spring-boot-starter-actuator`. Зонд: `GET /actuator/health` и `/actuator/info` без токена → 404 `NOT_FOUND`. Зависимость добавлять тикет не разрешает. После слияния с T-005 (там actuator есть) пути заработают | косметика (вне границ T-013) | ничего в T-013; отметить, что health появится только вместе с T-005 |
| F6 | `booking-service/src/main/java/ru/mifi/hotelbooking/booking/security/SecurityErrorHandler.java:53-67` vs `GlobalExceptionHandler.java:163` | DRY (рубрика качества) | Сборка `ErrorDto` (`clock.instant()`, `code.status()`, `code.name()`, `MDC.get(traceId)`) повторена в двух классах; ради этого `TRACE_ID_MDC_KEY` стал `public` | косметика | вынести фабрику `ErrorDto.of(code, message, path, clock)` (или маленький `ErrorDtoFactory`-бин) и звать её из обоих мест |
| F7 | `booking-service/src/main/java/ru/mifi/hotelbooking/booking/service/impl/AuthServiceImpl.java:60-64` | Транзакция чтения не должна держать соединение дольше, чем идёт работа с БД | `login` целиком в `@Transactional(readOnly = true)`, поэтому BCrypt (≈ 80 мс) выполняется при открытом соединении из пула. При массовом подборе паролей пул H2/Hikari быстрее исчерпается | косметика | убрать `@Transactional` с `login` (у `findByUsername` своя транзакция репозитория) или вынести `matches` из транзакционного метода |
| F8 | `booking-service/src/main/java/ru/mifi/hotelbooking/booking/security/AuthenticatedUserArgumentResolver.java:52` | Имя исключения должно отражать смысл | `UsernameNotFoundException` — исключение для `UserDetailsService`; здесь им сообщается «токен устарел». Работает, потому что это `AuthenticationException`, но читается как поиск по логину | косметика | своё `AuthenticationException` (например, `StaleTokenException`) или `InvalidBearerTokenException` |
| F9 | `booking-service/src/test/java/ru/mifi/hotelbooking/booking/service/impl/AuthServiceImplTest.java:75,108` | testing-conventions: блоки `// given`, `// when`, `// then`, разделённые пустой строкой | Используется совмещённый `// when / then` с `assertThatThrownBy` | косметика | `Throwable thrown = catchThrowable(...)` в `when`, проверки в `then` |
| F10 | `SecurityErrorHandler.handle` (403) | testing-conventions: каждое правило — тестом | 403 с настоящим токеном формирует `GlobalExceptionHandler.handleAccessDenied` (`@PreAuthorize` срабатывает внутри MVC). `SecurityErrorHandler.handle` при нынешних URL-правилах (ролей в них нет) не вызывается ни одним тестом. Поведение 403 при этом покрыто | косметика | unit-тест `SecurityErrorHandler` на оба метода или пояснение «страховка на случай URL-правил с ролями» |

## Совместимость с соседними ветками
Пробное слияние `git merge --no-commit --no-ff origin/<ветка>` поверх `review/booking-auth`, затем `git merge --abort`.

| Ветка | Конфликты | Комментарий |
|---|---|---|
| `feat/feign-resilience` (T-005) @ 58885a6 | **1 конфликт** modify/delete: `booking-service/.../controller/SpikeController.java` (T-013 удалил, T-005 добавил `GET /api/bookings/spike-recommend` + `HotelClientAdapter`). `GlobalExceptionHandler.java` и `application.yml` слились автоматически, дублей бинов и классов нет | Временная ветка: слияние, `SpikeController` удалён, `mvn -pl booking-service -am verify` → 140 тестов, **3 падения**: `HotelClientAdapterWireMockTest.spikeRecommend_user_returnsHotelList` и `spikeRecommend_breakerOpen_returns503` (контроллер удалён → 401) и `AuthApiIntegrationTest.login_wrongPasswordAndUnknownUser_returnIdentical401` (F1, `traceId`). Оркестратору: либо T-005 сохраняет `SpikeController` только со `spike-recommend` (тогда нужен и `ping`?), либо переводит тест на настоящий `GET /api/bookings/recommendations`. Временная ветка удалена |
| `feat/gateway-errors-docs` (T-012) @ 8b5a9ef | нет | Ветка трогает только `gateway/**`, слияние чистое. Gateway-тесты используют `/api/bookings/ping` только как строку маршрута, удаление контроллера им не мешает. Агрегатор документации T-012 опирается на открытый без токена `/v3/api-docs` Booking — T-013 его открыл. (Попутно: T-005 и T-012 конфликтуют между собой в `gateway/pom.xml` и `gateway/src/main/resources/application.yml` — к T-013 не относится) |
| `feat/hotel-reservations` (T-020) | — | ветки нет на `origin` (на `git fetch` 2026-10-28), пропущена |

## Проверено и верно
- Границы тикета: `git diff --name-only origin/feat/wave1...origin/feat/booking-auth` — все 24 файла в `booking-service/**`. Родительский `pom.xml` и `booking-service/pom.xml` не тронуты, новых зависимостей нет. Контракты, Flyway `V1__schema.sql` и сиды не изменены.
- Пути и методы: `POST /api/auth/register` → 201 (`@ResponseStatus(CREATED)`, без `Location`), `POST /api/auth/login` → 200. Аноним допущен ровно к этим двум `POST`: было `/api/auth/**`, сузили. Зонд: `POST /api/auth/refresh` → 401.
- `AuthResponse(accessToken, tokenType="Bearer", expiresIn=3600)` совпадает с security.md; `expiresIn` берётся из `JwtService.ttlSeconds()` (`ttl: 1h`).
- Регистрация переиспользует `UserService.create`: проверка логина, BCrypt и гонка на UNIQUE (`saveAndFlush`, `DataIntegrityViolationException` → 409) — без дублирования кода. Гонка на `users.username` закрывается откатом транзакции и 409. Перечитывание в новой транзакции здесь не нужно (контракт требует его только для броней).
- Сообщение `Invalid username or password` совпадает с errors.md. Тело 401 для неизвестного логина и неверного пароля одинаково (кроме `timestamp`/`traceId`).
- 401/403 приходят телом `ErrorDto`, `Content-Type: application/json`, причина не раскрывается (`Authentication required`/`Access denied`), стектрейсов нет. `GlobalExceptionHandler` пробрасывает `AuthenticationException`, а `AccessDeniedException` для анонима не превращает в 500 (общий `Exception.class` их не глотает).
- Сервисный токен без `uid` на `/api/bookings` → 403 `FORBIDDEN` (зонд), не 401/500.
- Битый JSON → 400 `BAD_REQUEST`, `text/plain` → 415 `UNSUPPORTED_MEDIA_TYPE`, пустые поля входа → 400 `VALIDATION_FAILED` с `fieldErrors` (зонд и `AuthControllerTest`).
- `@EnableMethodSecurity` в прод-`SecurityConfig` действительно работает: `SecurityConfigTest` без `TestSecurityConfig`, настоящий USER-токен → 403.
- Ключи: `PublicKeyFingerprintTest` зелёный, `keys/*.pem` не менялись. Пароли и токены не логируются (`log.info("user {} registered", id)`).
- OpenAPI: `@Tag`, `@Operation`, `@ApiResponse` (400/201/409/200/401) на обоих эндпойнтах; `@SecurityRequirements` снимает замок с auth в Swagger UI; `/v3/api-docs` содержит оба пути.
- Утверждений, верных только для старых версий Spring, не нашёл: `@MockitoBean` (Boot 3.4+), `dispatcherTypeMatchers(ERROR).permitAll()`, лямбда-DSL `HttpSecurity` — актуальны для Boot 3.5.16 / Security 6.5.11. Комментарий в коммите «BCrypt `matches` для >72 байт возвращает false» подтверждён тестом `login_passwordOver72Bytes_returns401` и зондом.
- Пакеты по слоям соблюдены (`service`/`service/impl`/`dto`/`exception`/`security`), контроллер без логики, конструкторная инъекция, тесты в формате given/when/then с `@DisplayName` по-русски, все `@SpringBootTest`/`@WebMvcTest` — `@ActiveProfiles("test")`, кроме `DemoSeedTest`, которому профиль `demo` нужен по назначению (ADR-009), и БД у него своя.
