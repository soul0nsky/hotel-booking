# Ревью T-030 — `feat/docs` @ 8483d32

## Итог
Сливать после правок: блокирующих замечаний нет. Есть 2 «портит»: в ADR-005 и ADR-008 потеряны пункты исходных ADR, а после слияния с `feat/wave2-fixes` перестанут работать примеры с `/actuator/circuitbreakers`. Остальное — косметика.

## Сборка
Команда: `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 mvn -q clean verify`, затем `mvn -q spotless:check` (обе из корня).
JDK: в контейнере был только JDK 21, поэтому поставлен `openjdk-17-jdk-headless` (apt). `mvn -v` → `Java version: 17.0.20.1`, Maven 3.9.11.
Результат: оба запуска — `EXIT 0`, в логе 0 строк `[ERROR]`. Surefire: eureka-server 1, gateway 54, hotel-service 170, booking-service 140 тестов — failures 0, errors 0, skipped 0.
`-q` подавляет сводку Maven, поэтому вместо неё последние строки лога:
```
2026-10-28T19:49:36.022Z  INFO [booking-service,,] 1410 --- [main] o.s.b.t.m.w.SpringBootMockServletContext : Initializing Spring TestDispatcherServlet ''
2026-10-28T19:49:36.022Z  INFO [booking-service,,] 1410 --- [main] o.s.t.web.servlet.TestDispatcherServlet  : Initializing Servlet ''
2026-10-28T19:49:36.023Z  INFO [booking-service,,] 1410 --- [main] o.s.t.web.servlet.TestDispatcherServlet  : Completed initialization in 1 ms
2026-10-28T19:49:36.033Z  INFO [booking-service,,] 1410 --- [main] r.m.h.b.controller.AuthControllerTest    : Started AuthControllerTest in 0.437 seconds (process running for 55.486)
EXIT 0                      <- mvn -q clean verify
EXIT 0                      <- mvn -q spotless:check
```

Код ветка не меняет: `git diff --stat origin/feat/wave2...origin/feat/docs` — 18 файлов, все `*.md`: `README.md`, `docs/**`, четыре `<module>/README.md`. База — `merge-base` = 7e634c4 (`origin/feat/wave2`). Родительский `pom.xml`, `application*.yml`, код, тесты и контракты не тронуты.

## Критерии приёмки
| № | Критерий | Статус | Доказательство |
|---|---|---|---|
| 1 | Все ссылки в Markdown ведут на существующие файлы | выполнен | Скрипт по всем 18 файлам: `grep -o '\]([^)]*)'` → `test -e "$(dirname f)/<путь без #якоря>"` — 0 битых. Якоря тоже проверены вручную против заголовков: `#демо-данные-профиль-demo` (database.md:191), `#hotel-hotel-service` (:24), `#booking-booking-service` (:120), `#booking-service-порт-8082` (README:177), `#hotel-management-service-порт-8081` (README:194), `#сборка-и-запуск` и оглавление README — все на месте |
| 2 | Mermaid-блоки синтаксически корректны | выполнен | 4 блока: README:23 `flowchart`, database.md `erDiagram` ×2, saga.md `sequenceDiagram`. Каждый отрендерен `@mermaid-js/mermaid-cli@11.4.2` (`mmdc`, Chromium из `/opt/pw-browsers`) — все `exit=0`, SVG 50–77 КБ, строки «Syntax error» нет |
| 3 | Пути, порты, свойства и классы сверены с кодом или контрактом | в основном выполнен | Сверено с кодом и живым прогоном — раздел «Проверено и верно». Расхождения — findings 1, 2, 4, 6, 7. Список «только из контракта / проверить после T-021» — ниже |
| 4 | Нет упоминаний `work/`, `T-NNN`, `GUIDE.md`, агентов и оркестрации | выполнен | `grep -nE 'work/\|T-[0-9]{3}\|GUIDE\.md\|PROGRESS\|оркестр\|агент\|ревью\|spec-reviewer\|RUBRIC'` по 18 файлам — 0 совпадений. Осталось `session_work.md` (ADR-001:6, adr/README.md:4) — это имя файла ТЗ, а не оркестрации; см. finding 9 |
| 5 | `mvn -q clean verify` не сломан | выполнен | См. «Сборка»: зелёный под JDK 17, изменены только `.md` |

Требования раздела «Что сделать» по отдельности:
- **README:** есть все обязательные разделы — схема, стек, запуск, demo, учётки, таблица эндпойнтов (12 Booking + 15 Hotel, совпадает со сводками `api-*.md`), Swagger, «как протестировать», ссылки, ограничения.
- **ADR:** 9 файлов и оглавление на месте. Перенесены не дословно — finding 1 и 2.
- **scenarios.md:** покрыты все 15 сценариев из тикета, переменные `TOKEN` и `ADMIN_TOKEN` получаются через `jq`.
- **database.md:** покрыты обе БД, `erDiagram`, Flyway, профиль demo и соответствие ТЗ.
- **README модулей:** gateway — 61 строка при норме 20–60, finding 10.
- **saga.md:** есть диаграмма с успехом, 409, сбоем с компенсацией и reaper, таблица исходов, два ключа идемпотентности, блокировки и Retry/Timeout/CB.

### Взято только из контракта (на базе 7e634c4 не проверить) — проверить после T-021
- `POST /api/bookings`: 201 + `Location`, повтор `requestId` → 200, `message` вида `Booking <id> cancelled: …` (scenarios §8, §10, §15).
- Автоподбор выбирает `roomId 7` (scenarios §9). Расчёт по сидам верен: 201 занят бронью 6, у 203 и 204 `times_booked = 0`, меньший id — 7.
- `DELETE /api/bookings/{id}`: 200, `BOOKING_ALREADY_STARTED`, `BOOKING_IN_PROGRESS`; `times_booked` 3 → 2 (scenarios §12).
- `GET /api/bookings/recommendations` — на базе отвечает **400**: путь уходит в `/{id}` с id = `recommendations` (проверено прогоном).
- Reaper: на базе `booking.reaper.enabled: false` с комментарием «появится в волне 2» (`booking-service/src/main/resources/application.yml:41`). Документы (saga.md §Reaper, scenarios §15 п.6) описывают его как работающий.
- Строки лога саги `booking {} PENDING created …`, `PENDING -> CONFIRMED`, MDC `bookingId`/`requestId` (scenarios §14, saga.md:19–23).
- Класс `BookingSagaService` (ADR-005:35) — в базе его нет.
- §15: тайминги ретраев, открытие breaker и `HALF_OPEN` через 10 с — конфигурация в yml совпадает, но поведение проверяется только на коде саги.

## Findings
| № | Место (файл:строка) | Утверждение / ожидание (источник) | Факт | Критичность | Как исправить |
|---|---|---|---|---|---|
| 1 | docs/adr/ADR-005-feign-resilience4j.md:26–29 | Тикет, п.2: «перенести ADR как есть». В исходном ADR-005 у CircuitBreaker есть `automaticTransitionFromOpenToHalfOpenEnabled=true`, `registerHealthIndicator=true (OPEN не переводит /actuator/health в DOWN — проверено, v1.1)` | Пункт выпал: список заканчивается на `ignoreExceptions`. При этом scenarios.md:380 опирается именно на автопереход («через 10 с — `HALF_OPEN`») | портит | Вернуть пункт без пометки «v1.1» |
| 2 | docs/adr/ADR-008-tracing-logging.md:12 и конец «Решения» | Исходный ADR-008: «`eureka-server` без трассировки: через него не идут бизнес-запросы (v1.1)» | Пункт выпал. Без него строка 12 «Во всех модулях: actuator + `micrometer-tracing-bridge-brave`» противоречит коду: в `eureka-server/pom.xml` есть только `spring-cloud-starter-netflix-eureka-server` | портит | Вернуть пункт про eureka-server |
| 3 | README.md:220; docs/saga.md:180–181; docs/scenarios.md:378; booking-service/README.md:49 | Доступ к `/actuator/circuitbreakers`, `/retries` — «с любым валидным токеном»; примеры вызывают их токеном USER (`$U`, `$TOKEN` user1) | На базе верно: прогон дал `cb user 200`. В `feat/wave2-fixes` (440a47d «ADMIN-only resilience actuator») `SecurityConfig` получает `EndpointRequest.to("circuitbreakers","retries").hasRole("ADMIN")`. После слияния все 4 места дадут 403 | портит (после слияния T-014) | Писать «с токеном ADMIN» и в примерах использовать `$A` / `$ADMIN_TOKEN`: так работает и на базе, и после T-014. Строку README:220 убрать из таблицы «Служебные пути (без токена)» — токен нужен |
| 4 | docs/scenarios.md:348; docs/adr/ADR-008-tracing-logging.md:31 | «в этих строках также `bookingId` и `requestId` из MDC»; «выводятся в шаблоне» | Шаблон в контракте security.md и во всех `application.yml` — `%5p [${spring.application.name:},%X{traceId:-},%X{spanId:-}]`, в нём нет `%X{bookingId}` и `%X{requestId}`. MDC заполнен, но в строку лога не попадает: виден только id из текста сообщения `booking {} …`. ADR противоречит контракту — решение за владельцем контрактов | косметика | scenarios: «id брони — в тексте сообщения». Противоречие ADR-008 и security.md вынести в отчёт |
| 5 | docs/scenarios.md:66–67 | `fieldErrors`: `size must be between 3 and 50` | В контейнере (локаль en) так и есть, проверено прогоном. Но сообщения Hibernate Validator берутся по локали JVM: curl не шлёт `Accept-Language`, и на машине с ru-локалью ментор увидит «размер должен находиться в диапазоне…» | косметика | Дописать «текст сообщения зависит от локали JVM» или проверять только `field` |
| 6 | docs/scenarios.md:382–383 | Hotel остановлен → «503 `SERVICE_UNAVAILABLE` … или ошибка соединения» | `GatewayErrorWebExceptionHandler.java:45–53`: `ConnectException` тоже даёт 503 `SERVICE_UNAVAILABLE`, «ошибки соединения» клиент не увидит | косметика | Оставить только «503 `SERVICE_UNAVAILABLE`» |
| 7 | docs/adr/ADR-007-times-booked.md:25 | «точные DTO — в спецификации OpenAPI Hotel и `hotel-service/README.md`» | В hotel-service/README.md:21 есть только имя `HotelStatsResponse`, полей DTO нет | косметика | Убрать ссылку на README модуля или сослаться на `api-hotel.md`-эквивалент: OpenAPI или `dto/HotelStatsResponse.java` |
| 8 | docs/adr/ADR-009-schema-flyway-seeds.md:35 | «CONFIRMED-брони сидов имеют те же `room_id`, даты и `request_id`, что и ACTIVE-резервации» | Перенесено из исходного ADR, но противоречит seeds.md и самому database.md:213–226: `bookings.request_id` = UUID `R(n)`, `room_reservations.request_id` = `"n:room"`. Совпадают только `booking_id`, `room_id` и даты | косметика | Уточнить: «тот же `booking_id` (ключ попытки `<bookingId>:<roomId>`), `room_id` и даты» |
| 9 | docs/adr/ADR-001-rest-paths.md:6; docs/adr/README.md:4 | Ссылки должны вести на файлы в репозитории | `session_work.md` — внутренний файл ТЗ, которого в репозитории нет. Номера строк `(:111)` ментору проверить нечем | косметика | Писать «ТЗ, п. …» без имени файла, или оставить пояснение в adr/README.md без имени файла |
| 10 | gateway/README.md | Тикет, п.5: README модуля — 20–60 строк | `wc -l` → 61 | косметика | Сократить на 1 строку |
| 11 | docs/adr/ADR-008-tracing-logging.md:35 и README.md (раздел «Известные ограничения», Zipkin) | Zipkin — «опционально через `docker compose`» | В репозитории нет `docker-compose*.yml`. README честно пишет «Zipkin не входит в поставку», но ADR отсылает к несуществующему файлу | косметика | В ADR: «опционально (Zipkin + `zipkin-reporter-brave`), в поставку не входит» |
| 12 | README.md:202, 210 | DELETE отеля/номера: «есть будущие брони → 409» | Контракт api-hotel.md: ACTIVE-резервация с `end_date > сегодня`, то есть и текущее проживание (start в прошлом, end в будущем) | косметика | «есть текущие или будущие брони» |
| 13 | docs/scenarios.md:374 | «после 5 сбоев в окне CircuitBreaker открывается» | Retry стоит снаружи CB, на один запрос приходится 3 вызова CB. При `minimumNumberOfCalls=5` breaker открывается уже на 2-м запросе клиента, и его 3-я попытка получает `CallNotPermittedException`. Формулировку легко прочесть как «5 запросов» | косметика | «уже на втором запросе: каждый запрос — 3 вызова, порог считается по вызовам» |

## Совместимость с соседними ветками
| Ветка | Конфликты | Комментарий |
|---|---|---|
| `feat/wave2-fixes` (T-014) @ 51f730a | нет | `git merge --no-commit --no-ff origin/feat/wave2-fixes` → «Automatic merge went well», потом `git merge --abort`. Дублей бинов и классов нет: docs-ветка меняет только `.md`. Смысловые расхождения после слияния: (a) finding 3 — actuator только для ADMIN. (b) T-014 включает `trusted-proxies` на Gateway (fec955d). На базе `Location` и `servers` в спецификации указывают на адрес сервиса: прогон дал `Location: http://192.0.2.2:8081/api/hotels/100` и `servers: [{"url":"http://192.0.2.2:8081"}]`. Значит, на базе «Try it out» в Swagger UI Gateway уйдёт мимо Gateway. Документы описывают поведение после T-014 («Location с путём…», hotel README `forward-headers-strategy`) — проверить после слияния. (c) DEBUG-логи `DispatcherServlet`/`RoutePredicateHandlerMapping` переезжают в профиль `demo`. Сценарий §14 работает (demo по умолчанию), но строку hotel-service/README.md «`logging.level…DispatcherServlet` — DEBUG» стоит уточнить: «в профиле demo» |
| `feat/booking-saga` (T-021) | — | На `origin` ветки нет (`git ls-remote origin refs/heads/feat/booking-saga` пусто) — пропущено. Что проверить после T-021 — список выше |

## Проверено и верно
- **Живой прогон.** Подняты jar из `mvn verify`: Eureka → Hotel → Booking → Gateway, JDK 17. Сценарии §1–7, §11, §13 и §14 повторены curl-ом через Gateway — все статусы, коды, сообщения и числа совпали с документом:
  - `INVALID_CREDENTIALS` без `WWW-Authenticate`;
  - 401 с `WWW-Authenticate: Bearer` и `X-Trace-Id`, `Invalid or expired token`, 403 `Access denied`;
  - INTERNAL-пути: 404 с токеном и 401 без, `//` → 400; прямой USER на Hotel release → 403;
  - CRUD с id 100, `ROOM_NUMBER_TAKEN` с точным текстом, 409 на DELETE номера 1 и отеля 1;
  - фильтры и сортировки §5, включая `raw cyr 400` и тексты `startDate and endDate must be given together` / `Sorting by 'foo'…`;
  - рекомендации `103, 102, 101`, `[]` для `hotelId=999`, `Required parameter startDate is missing`;
  - статистика: `0.0417`, `idleRooms 202,203,204`, `totalOccupancyRate 0.0361`, `mostBooked`/`leastBooked` как в документе;
  - брони user1 `[1,2,5,7,9]`, чужая — 404 `Booking 1 not found`, `USER_HAS_BOOKINGS`;
  - один traceId в строках `gateway` (`Route matched`, `TraceIdWebFilter … -> 200`) и `hotel-service` (`DispatcherServlet`);
  - Eureka видит `GATEWAY, BOOKING-SERVICE, HOTEL-SERVICE`; `/swagger-ui.html` → 302 на `/swagger-ui/index.html`; `securitySchemes.bearerAuth` — http/bearer/JWT.
- **database.md** построчно совпадает с `V1__schema.sql` обоих сервисов и контрактами `db-*.md`: типы, NOT NULL, DEFAULT, имена всех FK/UNIQUE/CHECK, 5 индексов. Таблицы сидов совпадают с `V100__demo_data.sql`: 3 отеля, 12 номеров, 9 резерваций, 3 пользователя, 9 броней, `RESTART WITH 100`.
- **Стек в README** сверен с pom: Boot 3.5.16, Cloud 2025.0.3, MapStruct 1.6.3, Spotless 3.10.4, gjf 1.28.0, springdoc 2.8.17 (свойство `springdoc.version` в трёх модулях), WireMock 3.13.2, `springdoc-openapi-starter-webflux-ui` в Gateway.
- **Порты, маршруты, свойства** сверены с `application.yml`: 8761/8080/8081/8082, `RewritePath` документации, `springdoc.swagger-ui.urls` с именами `hotel-service`/`booking-service`, `LOCK_TIMEOUT=1000`, Feign 1000/2000, Resilience4J `hotel`/`hotelRelease`, `spring.profiles.default: demo` с профилем `demo` → `db/seed`.
- **Открытые пути Gateway** в README и gateway/README совпадают с `gateway/.../SecurityConfig.java` (`PUBLIC_PATHS` + `POST /api/auth/**`). `TraceIdWebFilter` ORDER = −101, `InternalPathBlockFilter` — `GlobalFilter`.
- **Классы, упомянутые в README модулей**, существуют в базе: `ServiceTokenProvider`, `AuthenticatedUserArgumentResolver`, `HotelFeignConfig`, `ResilienceLoggingConfig` (WARN на ретраи и CB, ERROR на исчерпание), `ReservationTransactions`, `RequestGuards`, `RoomRepository.findLockedById`/`findAllLockedByHotelId`, `FirewallRejectedHandler` и др. Тесты тоже существуют: `PublicKeyFingerprintTest` ×3, `InternalPathBlockTest` (4 написания + `//`), `ReservationIntegrationTest` (10 потоков → 1 ACTIVE / 9×409, надгробие, `ROOM_BUSY` + `Retry-After: 1`), `HotelClientAdapterWireMockTest` (все случаи, названные в booking README).
- **`@Retry`/`@CircuitBreaker` на `HotelClientAdapterImpl`:** confirm и recommend — `hotel` + CB, release — только `hotelRelease`. Совпадает с saga.md и ADR-005.
- **Таблица исходов в saga.md** дословно совпадает с таблицей `api-booking.md`. Автоподбор, правило release и `hotel_released`, отмена и reaper — по контракту.
- **ADR-001, 003, 004, 006, 007, 009** перенесены без потери решений. Внутренние ссылки заменены нейтральными формулировками, отмеченные «Проверено» пункты подтверждаются тестами.
- **Демо-учётки** (`admin12345`, `user12345`) рабочие: логин через Gateway даёт 200.
