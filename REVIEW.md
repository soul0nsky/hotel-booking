# Ревью T-021 — `feat/booking-saga` @ 0fb5d11

## Итог
Можно сливать: блокирующих замечаний нет. Одно «портит» (F1: `bookingId`/`requestId` лежат в MDC, но в лог не выводятся) правится вне границ T-021 — решает оркестратор. Остальное косметика.

## Сборка
Окружение: JDK 17 не было (стоял только 21) — установлен `openjdk-17-jdk-headless` 17.0.20.1 (apt). Maven 3.9.11 уже был.

```
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 mvn -q clean verify     # прогон 1 — EXIT=0
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 mvn -q clean verify     # прогон 2 подряд — EXIT=0
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 mvn -q spotless:check   # без замечаний, git status чист
```

Оба прогона (surefire-reports): booking-service 198 / hotel-service 170 / gateway 54 / eureka-server 1 —
0 failures, 0 errors, 0 skipped. Последние 15 строк вывода прогона 2 (`-q` оставляет только логи тестов; обрезано по ширине):

```
2026-10-28T20:15:35.175Z  INFO [booking-service,,] 3556 --- [main] .b.t.c.SpringBootTestContextBootstrapper : Found @SpringBootConfiguration ru.mifi.hotelbooking.booking.BookingServiceAppli
  .   ____          _            __ _ _
 /\\ / ___'_ __ _ _(_)_ __  __ _ \ \ \ \
( ( )\___ | '_ | '_| | '_ \/ _` | \ \ \ \
 \\/  ___)| |_)| | | | | || (_| |  ) ) ) )
  '  |____| .__|_| |_|_| |_\__, | / / / /
 =========|_|==============|___/=/_/_/_/
 :: Spring Boot ::               (v3.5.16)
2026-10-28T20:15:35.214Z  INFO [booking-service,,] 3556 --- [main] r.m.h.b.controller.AuthControllerTest    : Starting AuthControllerTest using Java 17.0.20.1 with PID 3556
2026-10-28T20:15:35.214Z  INFO [booking-service,,] 3556 --- [main] r.m.h.b.controller.AuthControllerTest    : The following 1 profile is active: "test"
2026-10-28T20:15:35.553Z  INFO [booking-service,,] 3556 --- [main] o.s.b.t.m.w.SpringBootMockServletContext : Initializing Spring TestDispatcherServlet ''
2026-10-28T20:15:35.553Z  INFO [booking-service,,] 3556 --- [main] o.s.t.web.servlet.TestDispatcherServlet  : Initializing Servlet ''
2026-10-28T20:15:35.554Z  INFO [booking-service,,] 3556 --- [main] o.s.t.web.servlet.TestDispatcherServlet  : Completed initialization in 1 ms
2026-10-28T20:15:35.559Z  INFO [booking-service,,] 3556 --- [main] r.m.h.b.controller.AuthControllerTest    : Started AuthControllerTest in 0.375 seconds (process running for 65.263)
VERIFY2_EXIT=0
```

## Критерии приёмки
| № | Критерий | Статус | Доказательство |
|---|---|---|---|
| 1 | `spotless:apply clean verify` под JDK 17 зелёный, `verify` 2 раза подряд | выполнен | два прогона `clean verify` → EXIT=0, 423 теста без падений; `spotless:check` чист (после `verify` `git status` пуст, т. е. `spotless:apply` ничего бы не поменял). `@RepeatedTest(5)` параллельной идемпотентности прошёл 10 раз из 10 |
| 2 | Тесты 1–16 существуют и названы | выполнен | таблица ниже |
| 3 | Живой стенд через Gateway :8080, профиль `demo` | выполнен | выдержки ниже |
| 4 | `SpikeController` удалён; `git grep -n "spike" booking-service/src/main` пусто | выполнен | `git grep -n -i spike origin/feat/booking-saga -- booking-service/src/main` → exit 1, пусто; файл удалён в 12eb54e |

### Тесты 1–16
| № | Тест (`класс#метод`) |
|---|---|
| 1 | `BookingSagaIntegrationTest#createBooking_pendingCommittedBeforeHotelCall` (WireMock `withFixedDelay(300)`, чтение репозитория из потока Jetty через `ServeEventListener`) |
| 2 | `BookingSagaIntegrationTest#createBooking_hotelConfirms_returns201AndConfirmed` (`equalToJson` с `"<id>:7"`, `Location`) |
| 3 | `BookingSagaIntegrationTest#createBooking_hotelConflict_cancelledWithHotelCodeAndReleased` |
| 4 | `BookingSagaIntegrationTest#createBooking_roomNotFound_cancelledWith404` |
| 5 | `BookingSagaIntegrationTest#createBooking_hotelFailsThreeTimes_cancelledAndReleasedWith503` |
| 6 | `BookingSagaIntegrationTest#createBooking_hotelTimesOut_cancelledAndReleasedWith503` (задержка 2,5 с > read-timeout 2 с) |
| 7 | `BookingSagaIntegrationTest#createBooking_breakerOpen_noConfirmButReleaseAnd503` |
| 8 | `BookingReaperIntegrationTest#reap_releaseFailedInSaga_retriesReleaseAndMarksReleased` (+ `#reap_releaseStillFails_keepsUnreleased`) |
| 9 | `BookingIdempotencyIntegrationTest#createBooking_sameRequestIdTwice_returns200WithSameBookingAndSingleConfirm`, `#createBooking_parallelSameRequestId_singleBookingNo500` (`@RepeatedTest(5)`, `CountDownLatch`, исход каждой задачи собран), `#createBooking_sameRequestIdDifferentBody_returnsFirstBooking` |
| 10 | `BookingIdempotencyIntegrationTest#createBooking_sameRequestIdDifferentUsers_twoBookings` |
| 11 | `BookingAutoSelectIntegrationTest#autoSelect_firstConflictSecondOk_confirmedWithSecondRoom`, `#autoSelect_allAttemptsRejected_cancelledNoRoomsAvailable`, `#autoSelect_hotelFailsOnFirstRoom_stopsReleasesAnd503`, `#autoSelect_emptyRecommendation_cancelledNoRoomsAvailable` (+ `#autoSelect_failureAndReleaseFails_keepsRoomForReaper`, `#autoSelect_recommendFails_cancelledWith503`) |
| 12 | `BookingReaperIntegrationTest#createBooking_reaperCancelsDuringConfirm_sagaReleasesAnd503` |
| 13 | `BookingReaperIntegrationTest#reap_stalePending_cancelledAndReleased_freshKept` (`MutableClock.advance(61 s)`), `#reap_stalePendingWithoutRoom_cancelledWithoutHotelCall` |
| 14 | `BookingCancelIntegrationTest#cancel_pending_returns409InProgress`, `#cancel_alreadyCancelled_returns200Unchanged`, `#cancel_startedConfirmed_returns409AlreadyStarted`, `#cancel_futureConfirmed_cancelsAndReleases`, `#cancel_foreignBookingAsUser_returns404`, `#cancel_foreignBookingAsAdmin_cancels` (+ `#cancel_futureConfirmedReleaseFails_returns200AndLeavesForReaper`) |
| 15 | `BookingControllerTest#createBooking_endDateNotAfterStartDate_returns400`, `#createBooking_startDateInPast_returns400`, `#createBooking_manualWithoutRoomId_returns400` (все — `VALIDATION_FAILED` + `fieldErrors[].field`) |
| 16 | `HotelClientAdapterWireMockTest#recommendations_user_returnsHotelListInHotelOrder`, `#recommendations_hotelValidationFailed_returns400WithFieldErrors`, `#recommendations_hotelFails_returns503` (+ `#recommendations_breakerOpen_returns503`, `#recommendations_hotelBadRequest_returns400`) |

### Живой стенд (критерий 3)
Jar-ы из `target/` (прогон 1), профиль `demo`, токен `user1/user12345` через `POST :8080/api/auth/login`.

```
POST /api/bookings {roomId:3, +30..+32 дн.}          → 201, X-Trace-Id: 6ae2570c4bcfb3034a6600f3cbc598d2, id=100 CONFIRMED
POST /api/bookings (тот же requestId)                 → 200, id=100 CONFIRMED, без Location
POST /api/bookings {autoSelect:true, hotelId:1}       → 201, id=101, roomId=2 (первый в порядке times_booked)
DELETE /api/bookings/100                               → 200, CANCELLED
GET /api/bookings/recommendations?...&limit=0          → 400 VALIDATION_FAILED, fieldErrors=[{field:limit,...}]
Hotel остановлен; POST /api/bookings {roomId:7}        → 503 HOTEL_UNAVAILABLE "Booking 102 cancelled: Hotel service is unavailable"
GET /api/bookings/102                                  → 200, status CANCELLED
```

Один traceId в трёх сервисах (успешная бронь):
```
[gateway,6ae2570c4bcfb3034a6600f3cbc598d2,def964cb350d342e] RoutePredicateHandlerMapping : Route matched: booking-service
[booking-service,6ae2570c4bcfb3034a6600f3cbc598d2,ccd0523a2a9efadf] BookingSaga : booking 100 PENDING created room=3 dates=2026-11-27..2026-11-29
[booking-service,6ae2570c4bcfb3034a6600f3cbc598d2,ccd0523a2a9efadf] HotelClientAdapterImpl : hotel confirm-availability room=3 requestId=100:3
[hotel-service,6ae2570c4bcfb3034a6600f3cbc598d2,b51f9f4e62d0e64c] ReservationTransactions : confirm room 3 booking 100 request 100:3: ACTIVE reservation 100 created, timesBooked 1
[booking-service,6ae2570c4bcfb3034a6600f3cbc598d2,ccd0523a2a9efadf] BookingSaga : booking 100 PENDING -> CONFIRMED
[gateway,6ae2570c4bcfb3034a6600f3cbc598d2,4a6600f3cbc598d2] TraceIdWebFilter : POST /api/bookings -> 201
```
Hotel остановлен (Gateway + Booking; до Hotel запрос не дошёл):
```
[booking-service,6ae2571efb86bfcc95b7c139d334c2cf,…] BookingSaga : booking 102 PENDING created room=7 dates=2026-11-27..2026-11-29
[booking-service,6ae2571efb86bfcc95b7c139d334c2cf,…] WARN ResilienceLoggingConfig : retry hotel: attempt 1 failed (…HotelUnavailableException…), next in 200 ms
[booking-service,6ae2571efb86bfcc95b7c139d334c2cf,…] WARN ResilienceLoggingConfig : retry hotel: attempt 2 failed (…), next in 400 ms
[booking-service,6ae2571efb86bfcc95b7c139d334c2cf,…] ERROR ResilienceLoggingConfig : retry hotel: gave up after 3 attempts: …
[booking-service,6ae2571efb86bfcc95b7c139d334c2cf,…] BookingSaga : booking 102 PENDING -> CANCELLED reason=Hotel service is unavailable
[booking-service,6ae2571efb86bfcc95b7c139d334c2cf,…] WARN ReservationReleaser : booking 102 release of room=7 failed, reaper will retry: …
[gateway,6ae2571efb86bfcc95b7c139d334c2cf,…] TraceIdWebFilter : POST /api/bookings -> 503
```
Hotel запущен снова — reaper добрал release:
```
20:12:38 [booking-service,6ae25736…,…] [scheduling-1] BookingReaper : booking 102 CANCELLED with unreleased room=7, reaper retries release
20:12:38 WARN ReservationReleaser : booking 102 release of room=7 failed, reaper will retry   (Hotel ещё не в кэше LoadBalancer)
20:13:08 [scheduling-1] BookingReaper : booking 102 CANCELLED with unreleased room=7, reaper retries release
20:13:09 ReservationReleaser : booking 102 released room=7
```
Попутно: `Location` через Gateway был `http://192.0.2.2:8082/api/bookings/100` — адрес Booking, а не Gateway. Это не T-021: на базе Gateway не шлёт `X-Forwarded-*`. Исправлено в соседней T-014 (`fec955d`, `trusted-proxies`).

## Findings
| № | Место (файл:строка) | Утверждение / ожидание (источник) | Факт | Критичность | Как исправить |
|---|---|---|---|---|---|
| F1 | `booking-service/src/main/resources/application.yml:101`; `service/impl/BookingMdc.java:17-20` | ADR-008: «`bookingId`, `requestId` — в MDC на время саги, **выводятся в шаблоне**». Тикет п. 7 | В MDC значения кладутся верно (проверено временным тестом: в событиях `BookingSaga` MDC содержит `bookingId`, `requestId`, после запроса пуст). Но шаблон `%5p [${spring.application.name:},%X{traceId:-},%X{spanId:-}]` их не печатает. Строки ретраев, адаптера и маппера в логе стенда без `bookingId`: `WARN … retry hotel: attempt 1 failed …`. Шаблон зафиксирован в security.md так же — противоречие ADR-008 ↔ security.md. Менять `logging` T-021 запрещено | портит | Оркестратору: решить, нужен ли `%X{bookingId:-}` в шаблоне (правка контракта и `logging.pattern.level` — после слияния T-014, она правит тот же блок). До этого `bookingId` виден только в тексте сообщений о переходах — для критерия 3 этого хватает |
| F2 | `service/impl/BookingSaga.java:100-104` ↔ ADR-004 §«Автоподбор» | ADR-004: «Тайм-аут/ошибка по номеру → сначала release этой попытки, **затем следующий номер**». api-booking.md v1 §«Автоподбор» п. 2: «**перебор прекращается**» | Код следует контракту (так велит тикет); тест `autoSelect_hotelFailsOnFirstRoom_stopsReleasesAnd503` проверяет `confirmCalls(12) == 0`. В отчёте исполнителя противоречия ADR и контракта не видно (в ветке его нет) | косметика (документ) | Оркестратору: выправить ADR-004 под контракт v1 (`feat/docs` уже пишет «перебор прекращается», `docs/saga.md`) |
| F3 | `exception/BookingCancelledException.java:23-26` | api-booking.md: итог CANCELLED → `message` содержит id брони (`Booking 42 cancelled: …`). errors.md: 500 → `message = "Unexpected error"` | Для 500 (Hotel 400/401/403 на confirm) id брони из ответа пропадает: выбран errors.md. Решение разумное, но это противоречие контрактов, а не решение исполнителя «молча» | косметика | Зафиксировать в журнале контрактов, что для 500 приоритет у errors.md |
| F4 | `service/impl/BookingSaga.java:125-127` | errors.md: `VALIDATION_FAILED` — «заполнен `fieldErrors`» | При 400 `VALIDATION_FAILED` от Hotel на recommend внутри саги `BookingCancelledException` не переносит `fieldErrors` → 400 без них. Практически недостижимо: даты уже провалидированы Booking, `hotelId` Hotel не валидирует (`RoomController.java:119-125`) | косметика | Либо переносить `fieldErrors` в `BookingCancelledException`, либо 400 от recommend внутри саги считать ошибкой конфигурации (500) |
| F5 | `service/impl/BookingSteps.java:62-67` ↔ `service/impl/BookingQueryServiceImpl.java:43-48` | DRY (рубрика) | Правило «своя; ADMIN — любая» продублировано дословно в двух бинах | косметика | Оставить один метод (например, `BookingSteps.findVisible`) и звать его из `BookingQueryServiceImpl` |
| F6 | `service/impl/BookingSaga.java:74-110` | spring-conventions: методы ≈ до 25 строк; `service/` — интерфейсы, `service/impl` — `@Service` | `bookAutoSelected` — 37 строк; `BookingSaga`, `BookingSteps`, `ReservationReleaser`, `BookingReaper` — `@Component` в `service/impl` без интерфейсов | косметика | Вынести тело цикла (одна попытка автоподбора) в отдельный метод; либо явно записать, что внутренние шаги саги без интерфейсов |
| F7 | `service/impl/ReservationReleaser.java:39-41`, `repository/BookingRepository.java:34` | api-booking.md §Release: «иначе (ретраи исчерпаны, 5xx) → WARN, добирает reaper» | Постоянный отказ release (409 `ROOM_ALREADY_BOOKED` по v1.1, 401/403 конфигурации) тоже оставляет `hotel_released = false`: reaper повторяет его вечно каждые 30 с. `findTop100…OrderByIdAsc` — при ≥100 таких строк до новых броней очередь не дойдёт. С ключом из своего `bookingId` 409 на release почти невозможен | косметика | Логировать постоянный отказ на ERROR и отличать его от временного; при желании сортировать выборку по `updated_at` |
| F8 | `booking-service/src/test/resources/application-test.yml:14-21` | testing-conventions: тесты проверяют прод-конфигурацию; Resilience4J из application.yml | В тестах выключен `automatic-transition-from-open-to-half-open-enabled`, хотя в проде он включён: поведение прод-настройки тестами не покрыто. Причина (коммит 0fb5d11) — `CircuitBreaker.reset()` в `@BeforeEach` не снимает таймер прежнего OPEN | косметика | Проверить, хватит ли в `@BeforeEach` `transitionToClosedState()` перед `reset()` (переход через state machine вызывает `preTransitionHook` и отменяет таймер). Если хватит — вернуть прод-настройку в тестах |
| F9 | `service/impl/BookingServiceImpl.java:45-51` | api-booking.md шаг 0: удалённый пользователь → 401 | Ловится любой `DataIntegrityViolationException`, а не только UNIQUE. Если пользователя удалят между проверкой в резолвере и INSERT, FK `fk_bookings_user` даст DIVE → перечитывание пусто → проброс → 500. Окно гонки — миллисекунды | косметика | Можно не трогать; при желании отличать нарушение `uq_bookings_user_request` по имени constraint |
| F10 | — (тестов нет) | Тикет п. 7: MDC на время саги, снять в `finally`; testing-conventions: правило → тест | Ни один тест не проверяет MDC (`grep -rn "MDC\|BookingMdc" booking-service/src/test` пусто). Поведение верное — проверено временным тестом (см. F1), который не закоммичен | косметика | Добавить тест с `ListAppender` на логгер `BookingSaga`: MDC содержит `bookingId`/`requestId`, после запроса пуст |

## Совместимость с соседними ветками
| Ветка | Конфликты | Комментарий |
|---|---|---|
| `feat/wave2-fixes` (T-014) @ 51f730a | нет | `git merge --no-commit --no-ff` — «Automatic merge went well»: авто-слияние только в `BookingControllerTest.java`. Дублей бинов и классов нет: T-014 добавляет `ExistingUserJwtAuthenticationConverter` и убирает `UserRepository` из резолвера, T-021 эти файлы не трогает. Слияние прогнано: `mvn -q -pl booking-service verify` на результате → EXIT=0, 206 тестов, 0 падений. T-014 заодно чинит `Location` через Gateway (см. стенд) |
| `feat/docs` (T-030) @ 8483d32 | нет | Только `*.md`. `docs/saga.md` совпадает с реализацией (автоподбор «перебор прекращается», release/reaper, отмена). Вне T-021: `docs/saga.md` пишет, что `/actuator/circuitbreakers` открыт «с любым валидным JWT», а T-014 делает его ADMIN-only — согласовать T-030 с T-014 |

## Проверено и верно
- **Границы**: `git diff --name-only origin/feat/wave2...origin/feat/booking-saga` — только `booking-service/**`. Не тронуты родительский и модульный `pom.xml`, `SecurityConfig.java`, `AuthenticatedUserArgumentResolver.java`, `AuthServiceImpl.java`. В `application.yml` добавлен только блок `booking.reaper.*` (`logging`/`management` не тронуты). Новых зависимостей нет.
- **Сага**: `BookingServiceImpl` без `@Transactional`; шаги — отдельный бин `BookingSteps`, вызовы идут через прокси. PENDING коммитится `saveAndFlush` до вызова Hotel (тест 1 и стенд). Ключ попытки `"<bookingId>:<roomId>"` (тест 2, стенд `requestId=100:3`). Переходы условные — `UPDATE … WHERE status = :from` с проверкой `== 1` (`BookingRepository.java`). `@Version` нет, как велит тикет.
- **Таблица «Ручной выбор»** — построчно: 200→201; 409→CANCELLED + код Hotel + release; 404→404 `ROOM_NOT_FOUND` + release (404 на release → `hotel_released = true`); 401/403→CANCELLED + 500 `Unexpected error`; 5xx/тайм-аут/нет соединения → 3 попытки + CANCELLED + release + 503; OPEN → confirm не вызывается, release через `hotelRelease` без CB.
- **Идемпотентность**: повтор → 200 без `Location`, тело не сравнивается. Гонку ловит `catch (DataIntegrityViolationException)` снаружи `@Transactional createPending` и перечитывает новой readOnly-транзакцией. Один `requestId` у разных пользователей → две брони.
- **Гонка с reaper**: проигранный `confirm` → release + 503. У reaper `cancelStalePending` дополнительно сверяет `updated_at < :updatedBefore`, поэтому не отменит бронь, у которой автоподбор только что сменил номер, и не снимет не тот номер.
- **Автоподбор**: `recommend` через instance `hotel`; до 3 номеров; `assignRoom` (условный, обновляет `updated_at`) перед каждой попыткой; 409/404 → следующий без release; сбой → стоп + release; пусто/все отказали → 409 `NO_ROOMS_AVAILABLE`, `hotel_released = true`.
- **Отмена**: PENDING → 409 `BOOKING_IN_PROGRESS`; CANCELLED → 200 без изменений; `startDate <= LocalDate.now(clock)` → 409 `BOOKING_ALREADY_STARTED`; будущая → условный CONFIRMED→CANCELLED, release, 200 при любом исходе release; чужая для USER → 404 `BOOKING_NOT_FOUND`; ADMIN → любая.
- **Reaper**: `@Scheduled(fixedDelay 30s)`, `@EnableScheduling` во вложенной конфигурации под `@ConditionalOnProperty(booking.reaper.enabled=true)` (`ReaperConfigTest`); в тестах `false`, метод зовётся напрямую; отработал на живом стенде.
- **`/recommendations`**: прокси Hotel с `startDate`, `endDate`, `hotelId`, `minCapacity`, `limit`. Порядок сохранён; 400 `VALIDATION_FAILED` с `fieldErrors` доходит до клиента (F8 ревью T-005 исправлен в `HotelErrorMapper`, проверено и на стенде); сбой и OPEN → 503. Литеральный путь не конфликтует с `/{id}`.
- **Валидация**: класс-валидатор с инжектом `Clock`, ошибки привязаны к полям `startDate`/`endDate`/`roomId`. `@FutureOrPresent` из записи контракта заменён по правилу README («класс-валидатором, не `@FutureOrPresent`»).
- **Безопасность**: `@PreAuthorize("hasAnyRole('USER','ADMIN')")` на классе контроллера; SERVICE-токен → 403 (`BookingControllerTest#getBookings_serviceRole_returns403`). Утечек в ответах нет: причины 5xx — константы, 500 → `Unexpected error`.
- **Логи** по формату контракта: `booking {} PENDING created room={} dates={}..{}`, `PENDING -> CONFIRMED`, `PENDING -> CANCELLED reason={}`; WARN на неуспешный release; MDC снимается в `finally` (временный тест).
- **OpenAPI**: `@Operation`/`@ApiResponse` на POST, DELETE, `/recommendations` в стиле соседних эндпойнтов.
- **Тесты**: AAA-блоки, `@DisplayName` по-русски; WireMock на динамическом порту; `MutableClock`; без фиксированных портов и Eureka. В конкурентном тесте собран исход каждой задачи, пустых `catch` нет.
