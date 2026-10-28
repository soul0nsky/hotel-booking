# Ревью T-005 — `feat/feign-resilience` @ 58885a6

База: `origin/feat/wave1` @ a638a81 (merge-base совпадает). Коммиты: `4df1e87` (tracing в hotel/gateway),
`58885a6` (Feign + сервисный токен + Resilience4J + spike). Дифф: 26 файлов, +1273/−0.

## Итог
Можно сливать: в самой ветке блокирующих дефектов нет. Но слияние с T-012 и T-013 требует правок F1–F3
в merge-коммите, иначе Gateway не стартует, а тест T-013 падает.

## Сборка
- JDK: в контейнере был только 21 → поставлен `openjdk-17-jdk-headless` (apt), `17.0.20.1`; Maven 3.9.11.
- `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 mvn -q clean verify` → **EXIT 0**.
  Первый прогон я прервал сам: пробные слияния шли в том же рабочем дереве. Второй прогон шёл на чистом дереве.
- Тесты (surefire): eureka-server 1, gateway 38, hotel-service 102, booking-service 116. Итого 257,
  failures 0, errors 0, skipped 0. Из них `HotelClientAdapterWireMockTest` 18/18 (15.3 с) и `ServiceTokenProviderTest` 2/2.
- `mvn -q spotless:check` → exit 0, правок нет.
- Последние 15 строк вывода `-q` — это логи тестов: stacktrace от намеренного теста wave1 «секрет не утекает»
  (`IllegalStateException: db password is hunter2`, `GlobalExceptionHandler : Unexpected error on GET /api/bookings/2`),
  а за ним строки старта контекста:
```
	at org.junit.platform.launcher.core.ClasspathAlignmentCheckingLauncherInterceptor.intercept(...)
	at org.junit.platform.launcher.core.InterceptingLauncher.execute(InterceptingLauncher.java:38)
	at org.junit.platform.launcher.core.DelegatingLauncher.execute(DelegatingLauncher.java:47)
	at org.apache.maven.surefire.junitplatform.LauncherAdapter.executeWithoutCancellationToken(LauncherAdapter.java:60)
	at org.apache.maven.surefire.junitplatform.LauncherAdapter.execute(LauncherAdapter.java:52)
	at org.apache.maven.surefire.junitplatform.JUnitPlatformProvider.execute(JUnitPlatformProvider.java:203)
	at org.apache.maven.surefire.junitplatform.JUnitPlatformProvider.invokeAllTests(JUnitPlatformProvider.java:168)
	at org.apache.maven.surefire.junitplatform.JUnitPlatformProvider.invoke(JUnitPlatformProvider.java:136)
	at org.apache.maven.surefire.booter.ForkedBooter.runSuitesInProcess(ForkedBooter.java:385)
	at org.apache.maven.surefire.booter.ForkedBooter.execute(ForkedBooter.java:162)
	at org.apache.maven.surefire.booter.ForkedBooter.run(ForkedBooter.java:507)
	at org.apache.maven.surefire.booter.ForkedBooter.main(ForkedBooter.java:495)

INFO [booking-service,,] ... AnnotationConfigContextLoaderUtils : Could not detect default configuration classes for test class [...]
INFO [booking-service,,] ... SpringBootTestContextBootstrapper : Found @SpringBootConfiguration ...BookingServiceApplication ...
```
- Стенд: собранные jar-ы `eureka-server`, `hotel-service`, `booking-service`, `gateway` (профиль по умолчанию `demo`).
  USER-токен получен через `POST :8080/api/auth/login` (`spike-user`/`spike`). После проверок все процессы остановлены.

## Критерии приёмки
Ред. 28.10 заменила spike-эндпойнты Hotel (`confirm-availability?delayMs/fail/conflict`) WireMock-тестами в Booking,
а `spike-confirm` — на `GET /api/bookings/spike-recommend`. Критерии 1–3 и 7 проверены в редакции 28.10.

| № | Критерий | Статус | Доказательство |
|---|---|---|---|
| 1 | Через Gateway с USER-токеном spike → 200, один `traceId` в Gateway/Booking/Hotel | **выполнен** (как `GET /api/bookings/spike-recommend`) | Стенд: 200 и список номеров. Строки:<br>`DEBUG [gateway,6ae246e5ab9fe326b7bc5c407b26398a,6a129e9decbfb75b] ... RoutePredicateHandlerMapping : Mapping [Exchange: GET http://localhost:8080/api/bookings/spike-recommend] to Route{id='booking-service'...`<br>`INFO [booking-service,6ae246e5ab9fe326b7bc5c407b26398a,981f0ae14277df72] ... HotelClientAdapterImpl : hotel recommend dates=2026-10-29..2026-10-30`<br>`DEBUG [hotel-service,6ae246e5ab9fe326b7bc5c407b26398a,2b6ad150991581e6] ... DispatcherServlet : GET "/api/rooms/recommend?startDate=2026-10-29&endDate=2026-10-30"`<br>Тест: `HotelClientAdapterWireMockTest#spikeRecommend_user_returnsHotelList` |
| 2 | 500 → 3 попытки с растущими интервалами → ошибка | **выполнен** | `#confirm_serverError_retriesWithBackoffThenUnavailable`: 3 запроса, пауза₁ ≥ 200, пауза₂ ≥ 400 и > пауза₁. Лог сборки: попытки в `14.728Z → 14.930Z (+202 мс) → 15.340Z (+410 мс)`, затем `ERROR retry hotel: gave up after 3 attempts`. Стенд (Hotel остановлен, LB 503): `52.752 → 52.958 (+206) → 53.366 (+408)`, `gave up after 3 attempts`, клиенту 503 `HOTEL_UNAVAILABLE` |
| 3 | Задержка 3000 > read-timeout → тайм-аут ~2 с, ретраи, ошибка | **выполнен** | `#confirm_slowerThanReadTimeout_timesOutAndRetries` (6.65 с, 3 запроса, `HotelUnavailableException`). Лог: `Read timed out` в `18.033Z`, `20.243Z (+2.21 с)`, `22.651Z (+2.41 с)` — это 2 с тайм-аута плюс пауза 200/400 мс |
| 4 | Серия ошибок → CB OPEN (`/actuator/circuitbreakers` или лог), следующие вызовы падают сразу | **выполнен** | `#confirm_repeatedFailures_openBreakerAndRejectWithoutCall`: OPEN, затем `CallNotPermittedException` и 0 запросов к Hotel. Стенд: 3 вызова за 0.68 / 0.24 / **0.028 с**, лог `circuit breaker hotel: State transition from CLOSED to OPEN` и `call not permitted`; `GET :8082/actuator/circuitbreakers` (с токеном) → `"state":"OPEN"` |
| 5 | USER-токен напрямую в Hotel `POST :8081/api/rooms/1/confirm-availability` → 403 | **не выполнен (вне ветки)** | Стенд: **404** `NOT_FOUND "No endpoint POST /api/rooms/1/confirm-availability"`: эндпойнта нет, ред. 28.10 отдала его T-020. Ещё хуже: wave1-заглушка `hotel-service/.../SpikeController.java:24` `POST /api/rooms/{id}/release` без `@PreAuthorize` → USER получает **200** `internal`. Это нарушение api-hotel.md §INTERNAL, но код Hotel этой ветке трогать нельзя. См. F4 |
| 6 | `mvn -q verify` зелёный; процессы остановлены | **выполнен** | См. «Сборка»; `pgrep -af "java -jar"` после остановки пуст |
| 7 | 409 не ретраится (1 попытка), 10 × 409 не открывают CB | **выполнен** | `#confirm_conflict_noRetryAndHotelCode` (1 запрос, код Hotel `ROOM_UNAVAILABLE`), `#confirm_tenConflicts_breakerStaysClosed` (10 запросов, CLOSED, `failedCalls = 0`). yml: `ignore-exceptions` у retry и CB, `application.yml:57-60,76-78` |
| 8 | При OPEN `release` проходит (отдельный instance без CB) | **выполнен** | `#release_breakerOpen_stillCallsHotel`: breaker OPEN, 1 вызов, ответ RELEASED. `HotelClientAdapterImpl.java:46` — только `@Retry(name = "hotelRelease")`. `#release_serverError_retriedThreeTimes` — 3 попытки |
| 9 | `GET /api/hotels/ping` через Gateway — одинаковый непустой `traceId` в Gateway и Hotel | **выполнен** | Стенд: `hotel-service 200`.<br>`DEBUG [gateway,6ae246f1e08fd65b4856c70073b09457,474e31460909d3f7] ... Mapping [Exchange: GET http://localhost:8080/api/hotels/ping]`<br>`DEBUG [hotel-service,6ae246f1e08fd65b4856c70073b09457,131f75f8ee1beed9] ... DispatcherServlet : GET "/api/hotels/ping"` |
| — | Ред. 28.10: сервисный токен (`sub`, `roles`, `exp-iat=300`), кэш до `exp−30 с` | **выполнен** | `#allCalls_carryCachedServiceToken`: confirm/release/recommend несут один и тот же Bearer; `sub=iss=booking-service`, `roles=[SERVICE]`, нет `uid`, 300 с. `ServiceTokenProviderTest`: 269 с — тот же токен, 270 с — новый |
| — | Ред. 28.10: 404 не ретраится | **выполнен** | `#confirm_roomNotFound_noRetry` (1 запрос, `ROOM_NOT_FOUND`, `failedCalls = 0`); 401/403 — `#confirm_unauthorizedOrForbidden_noRetryInternalError` |

## Findings
| № | Место (файл:строка) | Утверждение / ожидание (источник) | Факт | Критичность | Как исправить |
|---|---|---|---|---|---|
| F1 | `gateway/src/main/resources/application.yml:39-53` × `feat/gateway-errors-docs` | Слияние волны 2 не должно ломать старт Gateway | T-012 тоже добавляет top-level `management:` и `logging:`. Git сливает без конфликта (конфликт только в комментарии у `reactor`), и в файле оказываются **по два** `management:`/`logging:` (строки 55/60 и 77/84 результата). Пробное слияние + `mvn test -pl gateway` → 26 из 54 тестов в ERROR, `found duplicate key management` (SnakeYAML) — контекст не поднимается | портит (блокирует слияние второй ветки) | В merge-коммите оставить один блок `management.tracing` и один `logging`. Из T-005 сохранить `include-application-name: false`, `pattern.correlation: ""` и DEBUG `RoutePredicateHandlerMapping`. Зависимости actuator/brave в `gateway/pom.xml` дублируются в обеих ветках: git слил их в одну, но это надо проверить |
| F2 | `feat/booking-auth`: `AuthApiIntegrationTest.java:134` × эта ветка | Тесты T-013 зелёные после слияния | После слияния с T-005 `mvn verify -pl booking-service` → 140 тестов, **1 failure**: `login_wrongPasswordAndUnknownUser_returnIdentical401` сравнивает тела `ErrorDto` без `timestamp`, но с Micrometer Tracing у каждого ответа свой `traceId` (`...d623e121...` ≠ `...ff2e936f...`). По errors.md так и должно быть, тест T-013 это не учитывает | портит (красный CI после слияния) | В T-013 (или в merge-коммите) исключить из сравнения `traceId` вместе с `timestamp` |
| F3 | `booking-service/.../controller/SpikeController.java` × `feat/booking-auth` | — | Конфликт modify/delete: T-013 удаляет `SpikeController` (`/api/bookings/ping`), T-005 добавляет туда `spike-recommend` | косметика (ручное слияние) | При слиянии оставить версию T-005; `ping` можно убрать, если T-013 так решил |
| F4 | `hotel-service/.../controller/SpikeController.java:24-27` (wave1, не эта ветка) | api-hotel.md §INTERNAL: `release` только `hasRole('SERVICE')`, USER → 403; ADR-003 «Тест: USER-токен на confirm-availability напрямую в Hotel → 403» | USER → `POST :8081/api/rooms/1/release` = **200**; `confirm-availability` → 404 (нет эндпойнта). Критерий 5 в этой ветке не закрыть: код Hotel трогать запрещено | портит (дыра до T-020; к T-005 претензии нет) | T-020: удалить заглушку `release`, реализовать оба INTERNAL с `@PreAuthorize("hasRole('SERVICE')")` и тестом «USER → 403». Критерий 5 переносится в T-020 |
| F5 | `HotelClientAdapterWireMockTest.java:81-84` | testing-conventions: «нет инстанса» — сбой, ретраи (api-booking.md, таблица ручного выбора) | Тестовый `url` обходит Spring Cloud LoadBalancer. Путь «нет инстанса» (503 от `FeignBlockingLoadBalancerClient`) тестами не покрыт. На стенде работает: `status=503 ... during [GET] to [http://hotel-service...]` → ретраи → 503 | косметика (пробел в тестах) | Добавить тест с `SimpleDiscoveryClient` без инстансов (`spring.cloud.discovery.client.simple.instances` пусто) и `url` не задавать |
| F6 | `booking-service/pom.xml` (`feign-micrometer`), тестов нет | ADR-008: `traceparent` Booking→Hotel держится на optional-зависимости — без теста регресс не будет замечен | Автотеста нет. Моя временная проба (`@AutoConfigureObservability` + MockMvc с `traceparent: 00-0af7651916cd43dd8448eb211c80319c-…`) показала: WireMock получил `00-0af7651916cd43dd8448eb211c80319c-10b92c1a8f878de0-01`, trace тот же, span новый. Пробу не коммитил | косметика | Добавить такой тест в `HotelClientAdapterWireMockTest` (≈15 строк) |
| F7 | `HotelErrorMapper.java:82` | Сообщение об ошибке содержит реальный статус | Для 401 через `HttpRetryException` статус берётся из `statusOf` (=401), а текст — из `ex.status()` (= −1): в ERROR-логе `message=Hotel service responded with status -1` | косметика | Передавать в `parse` вычисленный `status` |
| F8 | `HotelErrorMapper.java:49-50` | errors.md: `VALIDATION_FAILED` ↔ `fieldErrors`; api-booking.md: «400 от Hotel → 400 клиенту» | Ответ Hotel `400 VALIDATION_FAILED` с `fieldErrors` превращается в `400 BAD_REQUEST` без `fieldErrors`: клиент не видит, какое поле неверно | косметика (актуально для `/recommendations`, волна 2) | Пробрасывать код Hotel (`VALIDATION_FAILED`/`BAD_REQUEST`) и `fieldErrors`, либо валидировать параметры в Booking до вызова |
| F9 | `booking-service/src/main/resources/application.yml:87` | security.md: «Всё остальное — authenticated() + роли методом» | `/actuator/circuitbreakers` и `/actuator/retries` открыты любому USER: проба → 200 с состоянием breaker. Аноним → 401, через Gateway не маршрутизируются | косметика | Ограничить ролью ADMIN (`EndpointRequest.to(...)`) или оставлять exposure только в профиле `demo` |
| F10 | `ServiceTokenProvider.java:50-63` vs `service/JwtService.java` (wave1) | Рубрика DRY | Сборка claims, усечение `iat` до секунд и заголовок RS256 скопированы из `JwtService.issue` | косметика | Общий приватный метод/компонент «выпустить JWT(claims, ttl)» |
| F11 | `hotel-service/.../application.yml:54`, `gateway/.../application.yml:53` | Логи прода — без DEBUG-шума (spring-conventions §Логирование: DEBUG — детали) | DEBUG `DispatcherServlet` / `RoutePredicateHandlerMapping` включён во всех профилях, в том числе в тестах. Gateway пишет полный URL с query | косметика | Перенести в профиль `demo` |
| F12 | `HotelClientAdapterWireMockTest.java:198-216, 284-309, 419-456` | testing-conventions: один тест — одно поведение; AAA | `confirm_unauthorizedOrForbidden…` проверяет два поведения. В `confirm_repeatedFailures…` в `// given` есть действие и assert. Тесты spike-контроллера лежат в классе тестов адаптера | косметика | Разделить 401/403; spike-тесты вынести в `SpikeControllerTest` |
| F13 | `controller/SpikeController.java:28-34` | spring-conventions §OpenAPI: `@Operation`/`@ApiResponse` на каждом эндпойнте | Нет (spike) | косметика | Добавить или исключить spike из springdoc |
| F14 | Тикет «Что сделать» п. 4 vs «Границы» | «Трассировка во всех модулях» vs «Можно менять: booking/hotel/gateway» | `eureka-server` не тронут — это верно по «Границам». Противоречие текстов — оркестратору | косметика (противоречие в тикете) | Уточнить тикет/ADR-008: eureka без трассировки |
| F15 | `booking-service/.../application.yml:74` | ADR-005: параметры CB перечислены явно | Добавлены `automatic-transition-from-open-to-half-open-enabled: true` и `register-health-indicator: true` — в ADR их нет. Проба: при OPEN `/actuator/health` остаётся `UP`, каскада нет | косметика | Дописать в ADR-005 / «Подтверждено спайком» |

## Совместимость с соседними ветками
Пробные `git merge --no-commit --no-ff` от `58885a6`, затем `git merge --abort`. Сборка результата — в отдельном worktree.

| Ветка | Конфликты | Комментарий |
|---|---|---|
| `feat/gateway-errors-docs` (T-012) @ 8b5a9ef | `gateway/pom.xml` (рядом добавлен springdoc), `gateway/src/main/resources/application.yml` (только строка комментария) | Скрытая поломка **F1**: дубли top-level `management:`/`logging:` → `DuplicateKeyException`, Gateway не стартует (26/54 тестов ERROR). Обе ветки добавляют actuator + brave + `context-propagation: auto` — пересечение зон. Дублей бинов/классов нет: `TraceIdWebFilter` есть только в T-012 |
| `feat/booking-auth` (T-013) @ fbc7f81 | modify/delete `SpikeController.java` (**F3**) | `GlobalExceptionHandler.java` и `application.yml` слились автоматически. После разрешения в пользу T-005 сборка booking: 140 тестов, 1 failure (**F2**, `traceId` в сравнении тел). Дублей бинов нет: `SecurityErrorHandler` (T-013) и `handleCallNotPermitted` (T-005) не пересекаются |
| `feat/hotel-reservations` (T-020) | — | Ветки нет на `origin` (`fatal: Not a valid object name`), проверка пропущена. Риск: T-020 удаляет/меняет `hotel-service/.../SpikeController` и `application.yml`, а T-005 трогает только yml Hotel (`management`/`logging`) — следить за дублями top-level ключей, как в F1 |

## Проверено и верно
- Границы: изменены только `booking-service/**`, `hotel-service/{pom.xml,application.yml}`, `gateway/{pom.xml,application.yml}`.
  Java-код Hotel и Gateway не тронут, корневой `pom.xml` не тронут.
- Зависимости — ровно названные в тикете/ADR: `spring-cloud-starter-openfeign`, `feign-micrometer` (13.6.1 из BOM),
  `spring-cloud-starter-circuitbreaker-resilience4j` (3.3.3 → resilience4j-spring-boot3 2.2.0), `spring-boot-starter-aop`
  (aspectjweaver 1.9.25.1), actuator, `micrometer-tracing-bridge-brave` (1.5.12; `context-propagation` 1.1.4 приходит
  транзитивно), `wiremock-standalone` 3.13.2 test. По `maven-metadata.xml` Maven Central это последняя 3.x, у 4.x только `4.0.0-beta.*`.
- `@FeignClient(name = "hotel-service")`, `@EnableFeignClients` вынесен в `FeignConfig`, а не на класс приложения — для
  слайсов это верно. Интерцептор токена — в конфигурации только этого клиента (`HotelFeignConfig` без `@Configuration`).
  Своего `Retryer` нет (grep). `spring-retry` нет в classpath, так что ретраев LoadBalancer нет. Feign — `Client.Default`
  (HttpURLConnection, `feign-hc5` отсутствует), поэтому обход `HttpRetryException` для 401 обоснован. Тест подтверждает: 401 без ретраев.
- Тайм-ауты `connect 1000 / read 2000` по ключу `spring.cloud.openfeign.client.config.hotel-service` (ADR-005).
  Retry `hotel`/`hotelRelease`: 3 попытки, 200 мс ×2, `retry-exceptions` = только `HotelUnavailableException`,
  `ignore` = `RoomConflict`/`HotelClient`/`CallNotPermitted`. CB `hotel`: окно 10, `minimumNumberOfCalls` 5, 50 %, 10 с,
  ignore бизнес-отказов — всё дословно по ADR-005. Retry снаружи CB подтверждён поведением: вторая серия обрывается
  `CallNotPermittedException`, а Retry её не повторяет.
- Маппинг ответов Hotel по таблице api-booking.md §«Ручной выбор»: 409 любой → `RoomConflictException` с кодом Hotel
  (неизвестный код → `ROOM_ALREADY_BOOKED`); 404 `ROOM_NOT_FOUND` → `HotelClientException(ROOM_NOT_FOUND)`; прочие 4xx →
  `INTERNAL_ERROR` + лог ERROR, клиенту `Unexpected error`; 5xx / 503 `ROOM_BUSY` / тайм-аут / reset / нет инстанса →
  `HotelUnavailableException`; OPEN → 503 `HOTEL_UNAVAILABLE` в `ErrorDto` с `traceId`. На стенде ответ:
  `{"status":503,"error":"HOTEL_UNAVAILABLE","message":"Hotel service is unavailable","path":"/api/bookings/spike-recommend","traceId":"6ae2…"}`.
- Ключ попытки `"<bookingId>:<roomId>"` (`HotelClientAdapter.attemptKey`); тела confirm/release совпадают с
  `ConfirmAvailabilityRequest`/`ReleaseRequest` api-hotel.md (проверено `equalToJson`). DTO `RoomResponse`/`ReservationResponse` —
  поле в поле по контракту, пакет `client/dto`.
- Сервисный токен: `iss`/`sub` = `booking-service`, `roles = ["SERVICE"]`, без `uid`, 300 с, перевыпуск в момент
  `exp − 30 с`. Метод `synchronized`, время от бина `Clock`. Токен и JWT не логируются: в логах только URL, статус и тело ответа Hotel.
- Hotel `GET /api/rooms/recommend` пускает SERVICE (`RoomController.java:118`) — сквозной вызов на стенде прошёл с сервисным токеном.
- Трассировка: шаблон ADR-008 `%5p [${spring.application.name:},%X{traceId:-},%X{spanId:-}]` во всех трёх модулях.
  Встроенные блоки Boot 3.5 (имя приложения, correlation) отключены — в строке один блок. В MDC Gateway `traceId`
  не пустой ни на GET, ни на проксируемых запросах. W3C `traceparent` передаётся Gateway→Booking→Hotel.
  `ErrorDto.traceId` заполнен.
- Логирование устойчивости: WARN на каждый ретрай с интервалом следующей попытки, ERROR на исчерпание, WARN на смену
  состояния CB и `call not permitted` — параметры через `{}`.
- Утверждения в комментариях проверены для текущих версий: `minimumNumberOfCalls` по умолчанию 100; без AOP аннотации
  не работают; `feign-micrometer` optional в openfeign-core 4.3.3; test slices не сканируют `@Configuration`;
  «с ретраями до ~7 с» — фактически 6.65 с.
- Тесты независимы от окружения: динамический порт WireMock, `eureka.client.enabled=false`, `@ActiveProfiles("test")`,
  breaker сбрасывается в `@BeforeEach`, часы фиксированы. Есть `@DisplayName` по-русски и блоки given/when/then.
