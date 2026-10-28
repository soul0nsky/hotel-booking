# Ревью T-020 — `feat/hotel-reservations` @ 48e4858

База: `origin/feat/wave1` @ a638a81 (merge-base совпадает). Коммиты ветки: e936fcf, 0252bf8, 4f94455, 48e4858.
Дифф: 49 файлов, все в `hotel-service/**`; `pom.xml` (родительский и модульный), схема Flyway, сиды и контракты не тронуты.

## Итог
Можно сливать: блокирующих замечаний нет. Ниже 1 противоречие в контракте (решает оркестратор) и мелкие замечания (логи, тесты 401, стиль), их можно исправить отдельно.

## Сборка
- JDK: в окружении был только JDK 21, поэтому поставил `openjdk-17-jdk-headless` (17.0.20.1) через apt. Сборка шла с `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64`. Maven 3.9.11.
- `mvn -q clean verify` (корень) → **EXIT=0**. Surefire: eureka-server 1, gateway 38, hotel-service 170, booking-service 96 тестов; 0 failures / 0 errors / 0 skipped.
- `mvn -q -pl hotel-service -am clean verify` (критерий 1) → **EXIT=0**, hotel-service: 170 тестов, 0 failures / 0 errors.
- `mvn -q spotless:check` → **EXIT=0**, правок нет.

Последние 15 строк `mvn -q -pl hotel-service -am clean verify` (при `-q` выводятся только логи тестов, ошибок Maven нет):
```
 /\\ / ___'_ __ _ _(_)_ __  __ _ \ \ \ \
( ( )\___ | '_ | '_| | '_ \/ _` | \ \ \ \
 \\/  ___)| |_)| | | | | || (_| |  ) ) ) )
  '  |____| .__|_| |_|_| |_\__, | / / / /
 =========|_|==============|___/=/_/_/_/

 :: Spring Boot ::               (v3.5.16)

... INFO ... [hotel-service] [main] r.m.h.h.c.HotelStatsControllerTest : Starting HotelStatsControllerTest using Java 17.0.20.1 ...
... INFO ... [hotel-service] [main] r.m.h.h.c.HotelStatsControllerTest : The following 1 profile is active: "test"
... INFO ... [hotel-service] [main] o.s.b.t.m.w.SpringBootMockServletContext : Initializing Spring TestDispatcherServlet ''
... INFO ... [hotel-service] [main] o.s.t.web.servlet.TestDispatcherServlet  : Initializing Servlet ''
... INFO ... [hotel-service] [main] o.s.t.web.servlet.TestDispatcherServlet  : Completed initialization in 1 ms
... INFO ... [hotel-service] [main] r.m.h.h.c.HotelStatsControllerTest : Started HotelStatsControllerTest in 0.728 seconds (process running for 33.919)
EXIT=0
```

## Критерии приёмки
| № | Критерий | Статус | Доказательство |
|---|---|---|---|
| 1 | `mvn -q -pl hotel-service -am clean verify` зелёный | выполнен | EXIT=0 под JDK 17, 170/170 тестов hotel-service (см. «Сборка») |
| 2 | демо-сиды: `GET /api/hotels/2/stats` (ADMIN) — 201 загружен, `idleRooms` = 202, 203, 204 | выполнен | Запустил `java -jar hotel-service/target/hotel-service-0.0.1-SNAPSHOT.jar --server.port=18081 --eureka.client.enabled=false` (профиль `demo` по умолчанию). Токен ADMIN подписал через openssl ключом `booking-service/.../keys/dev-private.pem` (его публичная часть совпадает с `hotel-service/.../keys/public.pem`). Ответ 200: `roomsCount 4, nightsInPeriod 30, occupiedRoomNights 5, occupancyRate 0.0417`, у 201 `occupiedNights 5`, `idleRooms [202, 203, 204]`. Тест: `DemoSeedIntegrationTest.demoProfile_hotelStatsScenario` (на уровне сервиса) |

Пункты «Что сделать» и «Ред. 28.10»:
| Пункт | Статус | Доказательство |
|---|---|---|
| confirm: одна транзакция под `findLockedById`, порядок проверок 1–7 | выполнен | `ReservationTransactions.java:37-75`: блокировка → поиск по `request_id` (п. 2, включая сверку `booking_id`) → `available` → пересечение → вставка и `times_booked+1`. Проверил по HTTP с токеном SERVICE на сидах: 409 `ROOM_ALREADY_BOOKED` (номер 1 на +11..+12), 409 `ROOM_UNAVAILABLE` (номер 4), 200, повтор — 200 с тем же `reservationId` |
| release: «надгробие», сверка `booking_id`, `times_booked −1` не ниже 0 | выполнен | `ReservationTransactions.java:78-111`. По HTTP: чужой `bookingId` → 409, release → RELEASED и `timesBooked` 0, неизвестный ключ → «надгробие» с датами `null`, поздний confirm → 409 `RESERVATION_RELEASED` |
| UNIQUE `request_id` → перечитать в **новой** транзакции | выполнен | `ReservationServiceImpl` ловит исключение снаружи бина `ReservationTransactions` (там `@Transactional`). Временный тест: два потока делают confirm с одним ключом на **разные** номера (блокировки разные), 30 прогонов → нарушение UNIQUE реально случилось 29 раз (в логе «duplicate request_id, re-reading in new transaction»). Итог каждого прогона: 1 OK + 1 × 409, резервация одна, ни одного 500. Текст исключения H2 содержит `UQ_RESERVATIONS_REQUEST_INDEX_E` |
| Lock timeout → 503 `ROOM_BUSY` + `Retry-After: 1` (confirm, release, DELETE) | выполнен | `GlobalExceptionHandler.java:55-66`; тесты `ReservationIntegrationTest.confirm_/release_/deleteRoom_roomLockedLongerThanTimeout_returns503` (блокировку держит второй поток через `TransactionTemplate`) |
| INFO-лог каждого решения | частично | все исходы confirm/release логируются с `roomId/bookingId/requestId`, кроме 404 (F2) |
| Контроллер INTERNAL: `@PreAuthorize("hasRole('SERVICE')")`, DTO, `@Operation` с пометкой INTERNAL | выполнен | `ReservationController.java`, DTO совпадают с `api-hotel.md` поле в поле; `ApiDocsIntegrationTest` проверяет оба пути и 503 |
| `StatsService`: SQL-агрегаты, `[from, to)`, defaults, валидация, 4 знака, `idleRooms` только `available`, топ/анти-топ 5, ADMIN | выполнен | native-агрегаты `RoomRepository.occupancyByHotel`, `HotelRepository.occupancyByHotels`. По HTTP: `to = from` → 400 `BAD_REQUEST`, период больше 366 дней → 400, USER → 403 `ErrorDto`. `/api/hotels/stats` на сидах → 200, топ-5 `201(3),101(2),102,202,301`, анти-топ без 104 |
| Тест конкурентности N=10 | выполнен | `ReservationIntegrationTest.confirm_parallelOverlappingBookings_exactlyOneWins`: `ExecutorService` + `CountDownLatch`, собираются исходы всех `Future`, пустых catch нет, проверяет 1 ACTIVE, 9 × 409, `times_booked` = 1 |
| Идемпотентность (последовательный и параллельный повтор) | выполнен | `confirm_repeatSameKey_returnsSameReservation`, `confirm_parallelSameKey_bothSucceedWithOneReservation` |
| Чужой ключ confirm/release → 409, ничего не меняется | выполнен | `confirm_keyOfAnotherBooking_…`, `release_keyOfAnotherBooking_…` |
| «Надгробие», поздний confirm, повтор release, не ниже 0 | выполнен | `release_beforeConfirm_…`, `release_active_releasesOnceAndRepeatIsNoop`, `release_timesBookedZero_doesNotGoNegative` |
| `available=false` → 409; полуоткрытое пересечение | выполнен | `confirm_unavailableRoom_returns409`, параметризованный `confirm_overlap_isHalfOpen` |
| Роли USER/ADMIN → 403 `ErrorDto`, SERVICE → 200 | выполнен | `ReservationControllerTest` (WebMvc) и `SecurityConfigTest.release_userAndAdminTokens_return403` / `release_serviceToken_returns200` на боевой цепочке с настоящими токенами; по HTTP USER и ADMIN → 403 `ErrorDto` |
| Статистика на фиксированных данных (подменённый `Clock`) | выполнен | `StatsIntegrationTest` (3), `StatsServiceImplTest` (7), `HotelStatsControllerTest` (6) |
| Ред. 28.10: открытые пути security.md, тест `/v3/api-docs` без токена | выполнен | `SecurityConfig.java:30-32`; `SecurityConfigTest.apiDocs_noToken_returns200`, `swaggerUi_noToken_isNotUnauthorized`; по HTTP 200 |
| `forward-headers-strategy: framework` | выполнен | `application.yml:4`; `SecurityConfigTest.createHotel_forwardedHeaders_locationPointsToGateway` |
| `@SpringBootTest` без `TestSecurityConfig`: USER → ADMIN-метод 403 `ErrorDto`, 401 без токена | выполнен | `SecurityConfigTest.createHotel_userToken_returns403ErrorDto`, `hotels_noToken_returns401ErrorDto` (проверяет `WWW-Authenticate: Bearer` и тело) |
| Токены из `JwtService` без фиксированного `Clock` в прошлом | выполнен | `SecurityConfigTest` не импортирует `FixedClockTestConfig`, часы системные |
| T-010 (1) даты при `available=false` игнорируются | выполнен | `RoomServiceImpl.java:70-73`; `RoomServiceImplTest:211`, `RoomSearchIntegrationTest:104` |
| T-010 (2) lock → 503 для DELETE и confirm/release | выполнен | см. выше |
| T-010 (3) DELETE отеля: `PESSIMISTIC_WRITE` строки отеля перед номерами | выполнен | `HotelServiceImpl.java:78-80`; `HotelServiceImplTest` проверяет порядок через `InOrder` |
| T-010 (4) интеграционные тесты фильтров и сортировок, `hotelId`, SERVICE → 403 | выполнен | `HotelSearchIntegrationTest` (city без регистра, кириллица; name подстрокой; сортировки name/city/createdAt), `RoomSearchIntegrationTest:84`, `SecurityConfigTest.rooms_serviceToken_returns403` |
| T-010 (5) экранирование `%`/`_` | выполнен | `HotelServiceImpl.escapeLike` + `escape '!'` в `HotelRepository.search`; `HotelSearchIntegrationTest` («ищется буквально») |
| `SpikeController`: заглушка release удалена, ping-и оставлены | выполнен | дифф `SpikeController.java` |

## Findings
| № | Место (файл:строка) | Утверждение / ожидание (источник) | Факт | Критичность | Как исправить |
|---|---|---|---|---|---|
| F1 | контракт `api-hotel.md` §Сводка, строка `POST /api/rooms/{id}/release` | Ошибки release в сводке: «400, 403, 404, 503». В §release: «Найдена резервация с другим `booking_id` → 409 `ROOM_ALREADY_BOOKED`». В `errors.md` `ROOM_ALREADY_BOOKED` описан только как «пересечение с ACTIVE-резервацией» | Код следует подробному разделу: 409 есть и в коде, и в `@ApiResponse` (`ReservationController.java`). Значит, противоречие внутри контракта, а не в ветке | косметика (контракт) | Оркестратору: в v1.1 добавить 409 в сводку release, а в `errors.md` — «ключ попытки другой брони» к `ROOM_ALREADY_BOOKED` |
| F2 | `hotel-service/.../service/impl/ReservationTransactions.java:172-173` | «Логи: INFO на каждое решение с `roomId`, `bookingId`, `requestId` и исходом» (api-hotel.md §release; тикет п. 1) | Решение 404 `ROOM_NOT_FOUND` не логируется: `lockRoom` бросает исключение без лога. По HTTP `release` на номер 999 → 404, в логе приложения записи нет; остальные 8 исходов залогированы | портит (наблюдаемость) | Логировать INFO `ROOM_NOT_FOUND` в `confirm`/`release` (или в `withDuplicateKeyRetry` по `NotFoundException`) |
| F3 | `hotel-service/src/test/.../config/SecurityConfigTest.java:155` | testing-conventions §Безопасность: «на каждый защищённый эндпойнт: аноним → **401**, тело — `ErrorDto`» | 401 проверен только для `release` (только статус, без тела) и `GET /api/hotels`. Для `confirm-availability`, `GET /api/hotels/{id}/stats` и `GET /api/hotels/stats` теста 401 нет. Само поведение верное (`anyRequest().authenticated()`; по HTTP `release` без токена → 401 + `WWW-Authenticate: Bearer` + `ErrorDto`) | портит (покрытие) | Добавить в `SecurityConfigTest` параметризованный тест без токена на 4 новых пути с проверкой `$.error = UNAUTHORIZED` |
| F4 | `ReservationServiceImpl.java:24, 91-94` | Нарушение UNIQUE `request_id` распознаётся по строке: `getMostSpecificCause().getMessage().toUpperCase().contains("UQ_RESERVATIONS_REQUEST")` | С H2 2.x работает: временный тест получил реальное сообщение `…PUBLIC.UQ_RESERVATIONS_REQUEST_INDEX_E ON PUBLIC.ROOM_RESERVATIONS(REQUEST_ID…)`. Но проверка привязана к тексту сообщения СУБД. Интеграционного теста этого пути в ветке нет: `ReservationServiceImplTest` подсовывает сообщение, написанное вручную | косметика | Брать `org.hibernate.exception.ConstraintViolationException#getConstraintName()` из цепочки причин. Добавить интеграционный тест «один ключ на два номера», как временный тест из этого ревью |
| F5 | `ReservationServiceImpl.java:50-66` и `GlobalExceptionHandler.java:59` | KISS, имена методов — глаголы по смыслу (spring-conventions §Стиль) | `withDuplicateKeyRetry` ловит `PessimisticLockingFailureException` только ради лога, а повтор делает `attemptOnceMore`. Один ROOM_BUSY пишется в лог дважды: INFO в сервисе и WARN в обработчике | косметика | Оставить один лог (INFO с `bookingId/requestId` в сервисе, без WARN в обработчике, или наоборот). Переименовать: `logLockTimeout(...)` / `retryOnDuplicateKey(...)` |
| F6 | `ReservationTransactions.java:37-75` (confirm, 39 строк тела), `:78-111` (release, 33 строки) | «Методы короткие (≈ до 25 строк)» (spring-conventions §Слои) | `confirm` и `release` длиннее нормы, в основном из-за многострочных `log.info` | косметика | Вынести проверки `rejectIfUnavailable`/`rejectIfOverlaps` и `activate(...)`/`releaseActive(...)` в приватные методы |
| F7 | `ReservationTransactions.java:159-161` | Контракт: сверяется только `booking_id` (api-hotel.md п. 2 и §release) | `isForeign` сверяет ещё и `room_id`. Если ключ той же брони пришёл на другой номер, ответ 409 `ROOM_ALREADY_BOOKED` (временный тест: release ключа номера A на номер B → 409). Поведение безопасное, ключ содержит `roomId`, но в контракте его нет, и в тестах ветки оно не закреплено | косметика | Закрепить тестом и попросить оркестратора дописать это в контракт (или убрать проверку номера) |
| F8 | `hotel-service/.../config/SecurityConfig.java:45` (унаследовано из wave1, в диффе не менялось) | security.md §«Открытые пути»: `POST /api/auth/**` открыт только для booking и gateway | В hotel-service путь `POST /api/auth/**` тоже `permitAll`, хотя эндпойнтов там нет. Тикет требует открытые пути «ровно как в контракте» | косметика | Удалить правило `requestMatchers(HttpMethod.POST, "/api/auth/**")` из hotel |
| F9 | `hotel-service/pom.xml` (база wave1) и `SecurityConfig.java:31` | `/actuator/health/**` и `/actuator/info` открыты без токена (security.md) | В hotel-service на базе нет `spring-boot-starter-actuator`: по HTTP `/actuator/health` и `/actuator/info` → 404 `NOT_FOUND`. Правила безопасности верные, но эндпойнтов пока нет. Actuator добавляет соседняя `feat/feign-resilience` | косметика (не дефект T-020) | После слияния T-005 проверить `/actuator/info`: в Boot 3.x по вебу по умолчанию выставлен только `health`, для info нужно `management.endpoints.web.exposure.include` |

## Совместимость с соседними ветками
Все соседние ветки отходят от той же базы a638a81. Пробное слияние: `git merge --no-commit --no-ff` в отдельном worktree, потом `git merge --abort`.

| Ветка | Конфликты | Комментарий |
|---|---|---|
| `feat/feign-resilience` (T-005) @ 58885a6 | нет | Задевает `hotel-service/pom.xml` (actuator, micrometer-tracing-bridge-brave) и `hotel-service/.../application.yml` (`management.tracing`, `logging.pattern`); с правкой `server.forward-headers-strategy` из T-020 сливается автоматически. На слиянии `mvn -q -pl hotel-service -am clean verify` → EXIT=0, 170/170. Клиентские DTO Booking (`client/dto/ConfirmAvailabilityRequest`, `ReleaseRequest`, `ReservationResponse`) поле в поле совпадают с DTO Hotel. Пути Feign `/api/rooms/{id}/confirm-availability` и `/release` совпадают. `HotelErrorMapper` читает `error` из `ErrorDto` и считает 503 временной ошибкой — совместимо с `ROOM_BUSY` |
| `feat/gateway-errors-docs` (T-012) @ 8b5a9ef | нет | В `hotel-service` не заходит. Агрегатор берёт `/hotel-service/v3/api-docs` → `RewritePath` на `/v3/api-docs`: путь T-020 открыл. Ветка выставляет `x-forwarded.prefix-enabled: false`, поэтому `forward-headers-strategy: framework` из T-020 не подставит префикс `/hotel-service` в `servers` спецификации |
| `feat/booking-auth` (T-013) @ fbc7f81 | нет | Затрагивает только `booking-service`. Дублей бинов и классов с hotel-service нет |

## Проверено и верно
- Границы: все 49 файлов в `hotel-service/**`; родительский и модульный `pom.xml`, `V1__schema.sql`, `V100__demo_data.sql` не менялись. Новых зависимостей нет.
- Блокировка и транзакции: поиск по `request_id` идёт **под** блокировкой строки номера (ADR-004, отклонённый вариант «проверка до блокировки» не повторён). `times_booked ±1` меняется в той же транзакции и под той же блокировкой. `ReservationTransactions` — отдельный прокси-бин, поэтому повтор после UNIQUE идёт в новой транзакции (README контрактов).
- H2 `LOCK_TIMEOUT=1000` и в `application.yml`, и в `application-test.yml`. Ожидание блокировки переводится в `CannotAcquireLockException`/`PessimisticLockingFailureException` → 503, без 500 (3 интеграционных теста + 10-поточный тест без 503/500).
- Коды и тело ошибок по HTTP с настоящими токенами: 401 (`WWW-Authenticate: Bearer`, `ErrorDto`), 403 `FORBIDDEN`, 400 `VALIDATION_FAILED` с `fieldErrors[endDate]`, битый JSON → 400 `Malformed request body` (без внутренностей Jackson), 415, 405, нечисловой `{id}` → 400, 404 `ROOM_NOT_FOUND`. Стектрейсов и секретов в ответах нет.
- `ErrorDto` для 401/403 из фильтров формирует `SecurityErrorHandler`. `@PreAuthorize` → `GlobalExceptionHandler.handleAccessDenied`, обработчик `Exception.class` его не перехватывает.
- Статистика: формулы `occupancyRate` (4 знака, `HALF_UP`, 0 при нуле номеров), пересечение `[start, end)` с `[from, to)` через `GREATEST/LEAST`, только ACTIVE, `idleRooms` только `available = true`, `mostBooked` по всем номерам, `leastBooked` только `available = true`. На сидах числа сходятся с seeds.md: отель 2 — 5 ночей; total = 13 / (12 × 30) = 0.0361.
- `/api/hotels/stats` не перехватывается `/api/hotels/{id}` (`HotelStatsControllerTest`).
- Комментарии про версии Spring верны для Boot 3.5 / Spring 6: `CannotAcquireLockException` — подкласс `PessimisticLockingFailureException`; `server.forward-headers-strategy: framework` регистрирует `ForwardedHeaderFilter`.
- Тесты: AAA-блоки, `@DisplayName` по-русски, `@ActiveProfiles("test")`, своя H2 на контекст (`hotel-test-${random.uuid}`). Данные каждый тест готовит сам (`TestData.clear()`), моки только в unit- и web-слое.
- Временные файлы (тест `ReviewProbeTest`, worktree для слияний) удалены и не закоммичены.
