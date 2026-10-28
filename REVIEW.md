# Ревью T-014 — `feat/wave2-fixes` @ 51f730a

## Итог
Можно сливать: все 12 пунктов выполнены, сборка зелёная 3 раза подряд. Блокирующих замечаний нет.
Нужны две мелкие правки текста (F1, F2) и решение оркестратора по F3 (README в `feat/docs` расходится с п. 6).

## Сборка
- Окружение: в контейнере был только JDK 21. Поставил `openjdk-17-jdk-headless` (17.0.20.1) через apt,
  сборка шла с `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64`. Maven 3.9.11 уже был установлен.
- `mvn -q clean verify` из корня: **3 прогона подряд, все rc=0** (~123 с каждый). `mvn -q spotless:check`: rc=0, правок нет.
- Число тестов по `surefire-reports`:

| Модуль | база `feat/wave2` @ 7e634c4 | `feat/wave2-fixes` @ 51f730a |
|---|---|---|
| gateway | 54 | 58 |
| hotel-service | 170 | 175 |
| booking-service | 140 | 148 |
| eureka-server | 1 | 1 |
| **итого** | **365** (0 failures) | **382** (0 failures, 0 errors, 0 skipped) |

Последние 15 строк вывода (`-q` печатает только лог тестов, итоговой строки BUILD нет, поэтому `rc` записан отдельно):
```
  .   ____          _            __ _ _
 /\\ / ___'_ __ _ _(_)_ __  __ _ \ \ \ \
( ( )\___ | '_ | '_| | '_ \/ _` | \ \ \ \
 \\/  ___)| |_)| | | | | || (_| |  ) ) ) )
  '  |____| .__|_| |_|_| |_\__, | / / / /
 =========|_|==============|___/=/_/_/_/

 :: Spring Boot ::               (v3.5.16)

... INFO [booking-service,,] ... AuthControllerTest : Starting AuthControllerTest using Java 17.0.20.1
... INFO [booking-service,,] ... AuthControllerTest : The following 1 profile is active: "test"
... INFO [booking-service,,] ... SpringBootMockServletContext : Initializing Spring TestDispatcherServlet ''
... INFO [booking-service,,] ... TestDispatcherServlet  : Initializing Servlet ''
... INFO [booking-service,,] ... TestDispatcherServlet  : Completed initialization in 0 ms
... INFO [booking-service,,] ... AuthControllerTest : Started AuthControllerTest in 0.744 seconds
RUN1 rc=0 / RUN2 rc=0 sec=123 / RUN3 rc=0 sec=124
```

## Критерии приёмки
| № | Критерий | Статус | Доказательство |
|---|---|---|---|
| AC1 | `spotless:apply clean verify` под JDK 17 зелёный, тестов не меньше базы | выполнен | 3/3 зелёных прогона, 382 ≥ 365; `spotless:check` rc=0 |
| AC2 | на каждый пункт 1–12 — тест или выдержка конфига | выполнен | см. строки ниже |
| AC3 | нет изменений вне пунктов | выполнен, с оговоркой | 18 файлов, все в `gateway/`, `booking-service/`, `hotel-service/`; `git diff --stat origin/feat/wave2 origin/feat/wave2-fixes -- '*pom.xml' eureka-server contracts` пустой; `SpikeController` не тронут. Сверх буквы тикета: `spring.profiles.default: demo` в gateway (`gateway/src/main/resources/application.yml:8`) — без этого п. 3 ничего не включает при обычном запуске, так же сделано в hotel и booking (F4) |
| 1 | Gateway: `X-Forwarded-*` уходят в сервисы, без `-Prefix` на маршруте документации | выполнен | `gateway/.../application.yml:26` (regex точно по тикету), `:31` `prefix-enabled: false`; `ForwardedHeadersTest.java:70,89` — HTTP-заглушка на `com.sun.net.httpserver` (в gateway нет ни WireMock, ни MockWebServer: `grep -i "wiremock\|mockwebserver" gateway/pom.xml pom.xml` пусто). **Проверил, что тест ловит регрессию:** с `-Dspring.cloud.gateway.server.webflux.trusted-proxies=` падают 2/2 (`expected: "localhost:33903"`); с `-D...x-forwarded.prefix-enabled=true` падает 1/2 (`Expecting value to be false but was true`). Комментарий `:21-25` сверил с байткодом `spring-cloud-gateway-server-webflux-4.3.5`: у бина `xForwardedHeadersFilter` стоит условие `TrustedProxies$XForwardedTrustedProxiesCondition` → `OnTrustedProxiesNotEmpty`, regex проверяется через `Matcher.matches()`, то есть целиком |
| 2 | Gateway actuator: `include: health,info`, тест health без токена → 200 | выполнен | `application.yml:81`; `gateway/.../SecurityConfigTest.java:104` — параметризованный тест: `/actuator/health` и `/actuator/info` → 200 |
| 3 | DEBUG `RoutePredicateHandlerMapping` только в `demo` | выполнен | `application.yml:93-100` — отдельный документ `on-profile: demo`; все `@SpringBootTest` gateway идут с `@ActiveProfiles("test")` |
| 4 | Booking: проверка удалённого пользователя в JWT-конвертере → 401 на всех эндпойнтах | выполнен | `ExistingUserJwtAuthenticationConverter.java:35-36` (`existsById`, `InvalidBearerTokenException` — исключение по смыслу), подключён в `SecurityConfig.java:70`; проверка из резолвера убрана (`AuthenticatedUserArgumentResolver.java:42`). Тесты: `SecurityConfigTest.java:163` (удалённый ADMIN на `/api/users` → 401, `WWW-Authenticate: Bearer`, `$.error=UNAUTHORIZED`), `AuthApiIntegrationTest.java:179` (удалённый USER на `/api/bookings` → 401, зелёный), `SecurityConfigTest.java:200` (SERVICE-токен без `uid` на `/api/users` и `/api/bookings` → 403, не 401) |
| 5 | `login` не держит соединение во время BCrypt | выполнен | `@Transactional(readOnly = true)` снят (`AuthServiceImpl.java:58-62`). Проверил временным тестом (spy `PasswordEncoder` + `TransactionSynchronizationManager`; удалён, не закоммичен): во время `matches` транзакции нет (`txActiveDuringMatches=[false]`). Неточный комментарий — F1 |
| 6 | `/actuator/circuitbreakers`, `/actuator/retries` — только ADMIN | выполнен | `SecurityConfig.java:59` `EndpointRequest.to("circuitbreakers", "retries")).hasRole("ADMIN")`; тесты `SecurityConfigTest.java:215` (USER → 403 `ErrorDto`, 2 пути) и `:233` (ADMIN → 200, 2 пути) |
| 7 | Booking DEBUG-логи только в `demo` | выполнен (делать было нечего) | `git grep -n -i debug origin/feat/wave2 -- booking-service` находит только вызов `log.debug` в `HotelErrorMapper.java:80`; уровней `DEBUG` в yml booking нет ни в базе, ни в ветке. Ветка booking-yml не меняла — это правильно |
| 8 | Hotel: исход `ROOM_NOT_FOUND` логируется на INFO | выполнен | `ReservationServiceImpl.java:67-70`, формат совпадает с остальными исходами в `ReservationTransactions` (`"{step} room {} booking {} request {}: <ИСХОД>"`); тест `ReservationIntegrationTest.java:310` проверяет вывод для confirm и release через `OutputCaptureExtension` |
| 9 | Hotel: параметризованный тест 401 на 4 новых пути | выполнен | `hotel-service/.../SecurityConfigTest.java:177` — 4 пути из тикета, `401`, `$.error=UNAUTHORIZED`, `WWW-Authenticate` начинается с `Bearer`, `$.path` |
| 10 | Hotel: убран `POST /api/auth/**` из открытых путей | выполнен | строка удалена из `hotel/config/SecurityConfig.java`; тест `SecurityConfigTest.java:196` — `POST /api/auth/login` без токена → 401 |
| 11 | Hotel: DEBUG `DispatcherServlet` только в `demo` | выполнен | `hotel-service/.../application.yml:59-66` — в документе `on-profile: demo` |
| 12 | `ApiDocsAggregationTest` стабилен | выполнен; причина не доказана (F2) | `@AutoConfigureWebTestClient(timeout = "30s")` с комментарием «почему» (`ApiDocsAggregationTest.java:17-22`). Три полных `verify` подряд — зелёные; время тестов класса ≤ 0,105 с, включая первый запрос |

## Findings
| № | Место (файл:строка) | Утверждение / ожидание (источник) | Факт | Критичность | Как исправить |
|---|---|---|---|---|---|
| F1 | `booking-service/.../service/impl/AuthServiceImpl.java:59` | Javadoc и тикет (п. 5): «у `findByUsername` своя короткая транзакция» | Это неверно. Объявленные в интерфейсе query-методы Spring Data не наследуют `@Transactional(readOnly = true)` от `SimpleJpaRepository`. Временный тест с `logging.level.org.springframework.transaction=TRACE` показал: `TransactionInterceptor: No need to create transaction for [...SimpleJpaRepository.findByUsername]: This method is not transactional.` Сам фикс верный: без транзакции соединение отдаётся в пул сразу после запроса | косметика (комментарий вводит в заблуждение) | Переписать на «`findByUsername` выполняется без транзакции: соединение возвращается в пул сразу после запроса, BCrypt его не держит» |
| F2 | `gateway/.../ApiDocsAggregationTest.java:17-21` | Тикет п. 12: найти причину медленного первого ответа | В комментарии причина — холодный первый запрос (~1–2 с), остальные ≤ 0,2 с. Но по тикету падали **5 из 5** тестов, а холодный первый запрос объясняет максимум одно падение (контекст кэшируется между тестами класса). Значит, дело в общей нагрузке на машину, а не только в первом запросе. У меня не воспроизвелось: в 3 прогонах тесты укладывались в ≤ 0,105 с, включая первый. Таймаут 30 с — допустимый запасной вариант тикета, тест стабилен | косметика | Поправить комментарий: «под нагрузкой (параллельные сборки) таймаут превышали все запросы, не только первый; причина — нехватка CPU, а не код». Либо приложить лог с временем каждого из 5 запросов |
| F3 | `feat/docs`: `README.md:220`, `booking-service/README.md:44-49`, `docs/scenarios.md:378` | После п. 6 `/actuator/circuitbreakers` и `/actuator/retries` открыты только ADMIN | В документации написано «с любым валидным токеном», а примеры curl идут с токеном `user1` / `$U` (USER). После слияния обеих веток эти шаги вернут 403 | портит (документация после слияния будет неверной) | В T-030 (или правкой оркестратора) заменить в примерах токен на admin и исправить строку таблицы README |
| F4 | `gateway/src/main/resources/application.yml:7-8` | Тикет перечисляет изменения точечно | Добавлен `spring.profiles.default: demo` — этого в тикете нет. Без него п. 3 при обычном запуске не включает DEBUG вовсе. В `feat/docs` (`README.md:145`, `docs/database.md:19`, ADR-009) сказано «в Hotel и Booking `spring.profiles.default=demo`» — теперь это верно и для Gateway | косметика | Оставить; отметить в отчёте T-014 и в доках T-030 |
| F5 | `hotel-service/src/main/resources/application.yml:42-45` (вне тикета) | `security.md` «Открытые пути»: «все сервисы — `/actuator/health/**`, `/actuator/info`» | В Hotel нет `management.endpoints.web.exposure.include`, значит по умолчанию Boot 3.5 открыт только `health`, и `/actuator/info` отвечает 404. Тот же дефект, что F5 ревью T-012 у Gateway, но в Hotel. В booking `info` открыт (`include: health,info,circuitbreakers,retries`) | косметика, вне объёма T-014 | Отдельным тикетом: `include: health,info` в hotel и тест, как `gateway/.../SecurityConfigTest.java:104` |
| F6 | `booking-service/.../security/ExistingUserJwtAuthenticationConverter.java:35` | — | На каждый запрос с пользовательским токеном теперь идёт `SELECT` (`existsById`), включая открытые пути с приложенным токеном. Это прямое требование тикета, и токен удалённого пользователя на открытом пути (`/api/auth/login`) тоже получит 401 — так Resource Server ведёт себя для любого невалидного Bearer. Если БД недоступна, `DataAccessException` из конвертера — не `AuthenticationException` и пойдёт по пути 500, а не 401 | косметика (к сведению) | Не править; при желании отметить в README booking |

## Совместимость с соседними ветками
| Ветка | Конфликты | Комментарий |
|---|---|---|
| `feat/booking-saga` (T-021) | — | На `origin` ветки нет (`git rev-parse origin/feat/booking-saga` → unknown revision), пропущена |
| `feat/docs` (T-030) @ 8483d32 | нет | `git merge --no-commit --no-ff origin/feat/docs` → «Automatic merge went well», конфликтующих файлов нет, `merge --abort`. Дублей классов и бинов нет: `feat/docs` меняет только `*.md`. Есть смысловое расхождение — F3 (actuator только ADMIN), плюс F4 (default-профиль gateway). `hotel-service/README.md:36` (DEBUG `DispatcherServlet`) остаётся верным, потому что `demo` — профиль по умолчанию; стоит уточнить «в профиле demo» |

## Проверено и верно
- Границы: все изменения в `gateway/**`, `booking-service/**`, `hotel-service/**`. Родительский `pom.xml`, `eureka-server/**`, модульные `pom.xml` и контракты не тронуты, новых зависимостей нет: в тестовой заглушке — JDK `com.sun.net.httpserver`.
- `SpikeController` не изменён.
- 401 из конвертера: `InvalidBearerTokenException` → entry point Resource Server → `SecurityErrorHandler.commence`. Ответ: `WWW-Authenticate: Bearer`, `ErrorDto` с `UNAUTHORIZED` и сообщением `Authentication required`, причина наружу не уходит (errors.md).
- SERVICE-токен (ADR-003, без `uid`) проходит конвертер. Нечисловой `uid` по-прежнему даёт 403 в резолвере.
- Резолвер больше не ходит в БД, проверка выполняется ровно в одном месте. `@MockitoBean UserRepository` убран из `BookingControllerTest`/`UserControllerTest`, где он больше не нужен; в `AuthControllerTest` остался — его требует импортированный прод-`SecurityConfig`.
- Порядок правил booking: `permitAll` для health/info/api-docs стоит раньше `EndpointRequest.to(...)`. `circuitbreakerevents`/`retryevents` не открыты (`include: health,info,circuitbreakers,retries`), обходного пути к событиям нет.
- Тесты USER/ADMIN на actuator используют `jwt()` post-processor: проверяется только URL-правило, конвертер не участвует. Для п. 6 этого достаточно.
- `trusted-proxies`: regex из тикета побуквенно; IPv6-loopback в форме `0:0:0:0:0:0:0:1` совпадает с `InetAddress.getHostAddress()`; `prefix-enabled: false` сохранён.
- Комментарий про `XForwardedHeadersFilter` верен для Gateway 4.3.5 (сверено с байткодом, см. п. 1). Старое утверждение «верно только для старых версий» исправлено.
- Hotel: catch `NotFoundException` в `withDuplicateKeyRetry` перебрасывает исключение, статус и код ответа не меняются (404 `ROOM_NOT_FOUND`).
- Тесты в стиле AAA с `// given / when / then`, имена `method_condition_result`, `@DisplayName` по-русски, у всех `@SpringBootTest` есть `@ActiveProfiles("test")`. Порты динамические (`RANDOM_PORT`, `HttpServer` на порту 0), заглушка останавливается в `@AfterAll`.
- Временные файлы ревью (тест транзакции login, worktree базы и пробного слияния) удалены или лежат вне репозитория, не закоммичены.
