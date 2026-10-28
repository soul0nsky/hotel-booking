# Разборы — учебный блок

> Пишет агент `analyst` после каждого тикета, до удаления ветки. Шаблон — `../templates/LEARN.md`.
> Читать по порядку: каждый разбор опирается на предыдущие.

## Оглавление

| Тикет | Разбор | Тема | Техника оркестрации |
|---|---|---|---|
| T-000 | [T-000-scaffold.md](T-000-scaffold.md) | Каркас оркестрации: роли, skills, git-flow, ADR, план | независимое ревью (2 Sonnet, 28 findings), роли и skills, два потока git |
| T-001 | [T-001-build-skeleton.md](T-001-build-skeleton.md) | Multi-module Maven, BOM, Spotless, инцидент F1 (версия JDK инструментов сборки) | независимая перепроверка отчёта, правка в одну строку, хук `_agents.jsonl` |
| T-002 | [T-002-eureka.md](T-002-eureka.md) | Service Discovery: Eureka Server и клиенты, `defaultZone`, изоляция тестов | правка противоречивого тикета до ready, критерий JDK 17 из урока T-001, независимая перепроверка, finding про `mvn install` |
| T-003 | [T-003-gateway-routes.md](T-003-gateway-routes.md) | Gateway: маршруты `lb://` через Eureka, глобальный фильтр блока INTERNAL-путей, нормализация пути, тест с контролем 503 | чинить роль, а не только результат (finding F1 → `implementer` грузит `testing-conventions`), уточнение тикета до ready, ревью Opus |
| T-005 | [T-005-feign-resilience-tracing.md](T-005-feign-resilience-tracing.md) | OpenFeign Booking→Hotel, сервисный JWT, Retry + CircuitBreaker (Resilience4J), тайм-ауты, сквозной traceId (Micrometer Tracing), WireMock-тесты | 4 параллельные облачные сессии от общей базы, редакция тикета под разделение зон, ревью облаком effort high, пробное слияние волны (скрытый дубль YAML-ключей) |
| T-012 | [T-012-gateway-security.md](T-012-gateway-security.md) | Gateway: `ErrorDto` на 401/403/404/503, `X-Trace-Id` через `WebFilter` и `beforeCommit`, `ErrorWebExceptionHandler`, агрегатор Swagger | ревью с HTTP-заглушкой вместо сервиса (finding про `X-Forwarded-*`), заморозка контракта открытых путей, конфликт зон с T-005 |
| T-013 | [T-013-booking-auth.md](T-013-booking-auth.md) | Booking: регистрация и вход на BCrypt, одинаковые 401 и dummy `matches`, `AuthenticationEntryPoint`/`AccessDeniedHandler`, токен удалённого пользователя | ред. 28.10 по ревью волны 1, тест на прод-конфиге без `TestSecurityConfig`, ревью-«зонд» (finding F2), modify/delete при слиянии |
| T-020 | [T-020-hotel-reservations-stats.md](T-020-hotel-reservations-stats.md) | Hotel: confirm/release под `PESSIMISTIC_WRITE`, идемпотентность по `request_id`, «надгробие», повтор в новой транзакции, 503 `ROOM_BUSY`, статистика SQL-агрегатами | владелец зоны в волне, совпадение DTO двух сессий через контракт, ревью effort high с воспроизведением гонки UNIQUE, повторный запуск ревью |

## Глоссарий техник и терминов

| Термин | Что это | Где встретилось впервые |
|---|---|---|
| Оркестратор | главная сессия (Opus): планирует, режет тикеты, ревьюит, не пишет массовый код | T-000 |
| Субагент | отдельный экземпляр модели со своей ролью, моделью и набором инструментов (`.claude/agents/*.md`) | T-000 |
| Skill | файл правил, который агент загружает перед работой (`.claude/skills/*/SKILL.md`) | T-000 |
| ADR | Architecture Decision Record — короткая запись «контекст → решение → последствия → отклонено» | T-000 |
| Заморозка контракта | API/DTO/схема фиксируются до параллельной работы, чтобы исполнители не разошлись | T-000 |
| Независимое ревью | проверка агентом с чистым контекстом, который не видел рассуждений автора | T-000 |
| Squash-merge | все коммиты ветки сливаются в `main` одним коммитом с новым сообщением | T-000 |
| Conventional Commits | формат `type(scope): описание` — `feat`, `fix`, `test`, `chore`, … | T-000 |
| Frontmatter агента | YAML-шапка роли: `name`, `description` (когда вызывать), `tools` (разрешённые инструменты), `model` | T-000 |
| SKIP vs FAIL | SKIP — проверять нечего (нет репо/коммитов), FAIL — правило нарушено; оба не путать | T-000 |
| Надгробие (tombstone) | запись RELEASED, которую `release` оставляет, если резервации ещё нет; поздний `confirm` её видит и получает 409 | T-000 |
| Развилка | решение, которое дорого переделывать; закрывается с пользователем до плана | T-000 |
| Метки источника | `[док]`, `[код]`, `[локально]`, `[непроверено]` у каждого утверждения плана | T-000 |
| Multi-module Maven | корневой pom (`packaging=pom`) со списком `<modules>`; модули наследуют его через `<parent>` | T-001 |
| BOM (scope import) | pom только с версиями; импорт в `dependencyManagement` (`type=pom`, `scope=import`) снимает ручные версии | T-001 |
| `pluginManagement` vs `plugins` | первое задаёт настройки плагина по умолчанию, второе подключает его в сборку | T-001 |
| `annotationProcessorPaths` | явный список аннотационных процессоров компилятора; порядок: lombok, binding, mapstruct | T-001 |
| Spotless / google-java-format | плагин и форматтер; `check` на фазе `verify` валит сборку при неверном формате, `apply` чинит | T-001 |
| Major version класса | номер формата `.class`: 61 = Java 17, 65 = Java 21; JVM не запускает класс новее себя | T-001 |
| Среда потребителя | проверять нужно на JDK/окружении проверяющего и без кэшей, а не только у автора | T-001 |
| Standalone Eureka | `register-with-eureka=false`, `fetch-registry=false`: сервер не регистрируется сам у себя | T-001 |
| Хук субагентов | `SubagentStart`/`SubagentStop` в `.claude/settings.json` пишут события в `work/logs/_agents.jsonl` | T-001 |
| Service Discovery / реестр | сервис регистрируется под именем, другие находят адрес по имени («телефонная книга», module_06:795) | T-002 |
| Eureka Server / Client | сервер хранит реестр (`@EnableEurekaServer`, порт 8761); клиент регистрируется и шлёт heartbeat | T-002 |
| `defaultZone` | `eureka.client.service-url.defaultZone` — адрес Eureka-сервера у клиента | T-002 |
| Heartbeat | периодический сигнал «я жив» от клиента; без него реестр выбрасывает инстанс | T-002 |
| `@EnableDiscoveryClient` | по лекции включает клиента; в современных версиях не нужна, работает автоконфигурация | T-002 |
| Имя в реестре | `spring.application.name` в верхнем регистре (`GATEWAY`, `HOTEL-SERVICE`) | T-002 |
| `@SpringBootTest(properties=...)` | свойства только для этого теста; безопаснее, чем `src/test/resources/application.yml`, который закрывает основной yml | T-002 |
| Consul | альтернатива Eureka: HTTP + DNS, KV, Raft, порт 8500 (module_06:858-870) | T-002 |
| API Gateway / Route / Predicate / Filter | единая точка входа; маршрут = id + URI + предикаты + фильтры (module_06:1491-1493) | T-003 |
| `lb://SERVICE-NAME` | URI маршрута: адрес берётся у LoadBalancer из реестра (Eureka), нужен `spring-cloud-starter-loadbalancer` (module_06:1507) | T-003 |
| `spring.cloud.gateway.server.webflux.routes` | актуальный префикс свойств маршрутов в Cloud 2025.0 (module_06:1534); старый `spring.cloud.gateway.routes` — deprecated | T-003 |
| Path-предикат | условие маршрута по шаблону пути; сравнивает строку с шаблоном, поэтому плохо подходит как защита (по отчёту агента не ловит `//`, `%2F`, `..`) | T-003 |
| Глобальный фильтр (`GlobalFilter`) | фильтр Gateway для всех маршрутов сразу; `Ordered` задаёт порядок; в лекции не упоминается | T-003 |
| `Mono<Void>`, `chain.filter(exchange)` | реактивный стиль фильтра: `setComplete()` — закончить ответ, `chain.filter` — передать дальше | T-003 |
| Нормализация пути | приведение пути к канонической форме до сравнения: декодирование %XX, регистр, лишние `/`, `.`/`..`, `;`-параметры | T-003 |
| Path traversal / обход проверки пути | приём, когда проверяющий и исполнитель по-разному понимают один путь (`..`, `%2e`, `//`, регистр) | T-003 |
| Fail-open / fail-closed | при сомнении пропустить / отказать; фильтр T-003 на битой %-кодировке пропускает (fail-open) | T-003 |
| Невырожденный тест (контроль) | тест, который может упасть: рядом проверяется, что без проверяемого механизма результат другой (503 вместо 404) | T-003 |
| 503 от `lb://` без инстансов | нет ни одного инстанса сервиса в реестре; позволяет отличить блок фильтра от отсутствия маршрута | T-003 |
| `@ParameterizedTest` / `@ValueSource` | один тест, запускаемый на списке значений; здесь — варианты написания пути | T-003 |
| Spike-контроллер | временный контроллер для проверки механики, помечен `// SPIKE: удалить в фазе 3` | T-003 |
| Пробел роли | ошибка исполнителя от того, что роль не загружала нужный skill; чинится в `.claude/agents/*.md`, а не только в результате | T-003 |
| Двойная защита (defense in depth) | блок на Gateway + `@PreAuthorize(SERVICE)` в Hotel (ADR-003): отказ одного слоя не открывает доступ | T-003 |
| OpenFeign / `@FeignClient` | декларативный REST-клиент: Java-интерфейс с `@GetMapping`/`@PostMapping`, адрес по имени из Eureka; включается `@EnableFeignClients` (module_06:145) | T-005 |
| `RequestInterceptor` (Feign) | код, который дописывает каждый исходящий запрос клиента; здесь — заголовок `Authorization: Bearer <сервисный токен>` | T-005 |
| Сервисный токен | JWT, который выпускает сам Booking для вызовов Hotel: `sub=booking-service`, `roles=[SERVICE]`, без `uid`, 5 минут, кэш до `exp − 30 с` | T-005 |
| Resilience4J | библиотека отказоустойчивости по умолчанию в Spring Cloud Circuit Breaker; аннотации `@Retry`, `@CircuitBreaker` (module_06:141-143) | T-005 |
| Retry с экспоненциальным backoff | ограниченные повторы с растущей паузой: 3 попытки, 200 → 400 мс | T-005 |
| Circuit Breaker: CLOSED / OPEN / HALF_OPEN | «предохранитель»: CLOSED — пропускает; OPEN — при доле сбоев ≥ порога сразу отказывает (`CallNotPermittedException`); HALF_OPEN — пробные вызовы | T-005 |
| `minimumNumberOfCalls` / sliding window | breaker оценивает долю сбоев только после N вызовов в окне последних M; по умолчанию N = 100 | T-005 |
| `retry-exceptions` / `ignore-exceptions` | списки исключений, которые повторяются / не повторяются и не считаются сбоем breaker (бизнес-отказ 409) | T-005 |
| Порядок аспектов Retry → CircuitBreaker | Retry снаружи: каждая попытка учитывается breaker-ом, OPEN не повторяется | T-005 |
| Адаптер (anti-corruption layer) | класс между Feign-клиентом и бизнес-кодом: переводит HTTP-ответы в доменные исключения | T-005 |
| Ключ попытки (`requestId`) | `"<bookingId>:<roomId>"`: повтор того же вызова несёт тот же ключ, и Hotel не создаёт дубль | T-005 |
| Micrometer Tracing / Brave | трассировка (бывший Sleuth): `traceId` — вся цепочка, `spanId` — участок одного сервиса; в логи через MDC (module_06:147) | T-005 |
| `traceparent` (W3C Trace Context) | HTTP-заголовок, в котором traceId передаётся следующему сервису; в Feign его ставит `feign-micrometer` | T-005 |
| MDC | Mapped Diagnostic Context — значения потока (traceId, spanId), которые шаблон лога печатает через `%X{traceId}` | T-005 |
| `spring.reactor.context-propagation: auto` | переносит контекст (traceId) между потоками Reactor; без него MDC в Gateway пуст | T-005 |
| WireMock | HTTP-заглушка в тестах: отдаёт заданные коды, задержки (`withFixedDelay`), обрывы (`Fault`) на случайном порту | T-005 |
| `@DynamicPropertySource` | подставить свойство теста во время запуска (например, URL WireMock со случайным портом) | T-005 |
| Пробное слияние волны | `git merge --no-commit --no-ff` веток-соседей и `--abort`: ловит поломки, которых нет ни в одной ветке отдельно | T-005 |
| Скрытый конфликт (дубль ключа YAML) | git сливает без конфликта, но в файле два одинаковых top-level ключа → `DuplicateKeyException` при старте | T-005 |
| Effort (high / medium) | уровень усилий модели в облачной сессии; ревью T-005 и T-020 — high, T-012 и T-013 — medium | T-005 |
| `WebFilter` vs `GlobalFilter` | `WebFilter` (WebFlux) видит каждый запрос, включая 401 и 404 без маршрута; `GlobalFilter` — только запросы с найденным маршрутом | T-012 |
| `response.beforeCommit(...)` | колбэк перед отправкой заголовков ответа; ставит заголовок независимо от того, кто пишет ответ | T-012 |
| `X-Trace-Id` | заголовок ответа с traceId: клиент сообщает его, по нему ищут строки в логах всех сервисов | T-012 |
| `ErrorWebExceptionHandler` | обработчик ошибок WebFlux вне контроллеров; `@Order(-2)` раньше стандартного Boot (−1) | T-012 |
| `ErrorDto` | единый формат ошибки контракта: `timestamp, status, error, message, path, traceId, fieldErrors` | T-012 |
| `ServerAuthenticationEntryPoint` / `AuthenticationEntryPoint` | что ответить неаутентифицированному (401); реактивная и сервлетная версии | T-012 |
| `ServerAccessDeniedHandler` / `AccessDeniedHandler` | что ответить при нехватке прав (403) из фильтров Security | T-012 |
| Firewall Security (`StrictServerWebExchangeFirewall`) | отвергает подозрительные запросы (`//` в пути) до остальных фильтров; ответ задаёт `ServerExchangeRejectedHandler` | T-012 |
| Агрегатор Swagger | одна страница Swagger UI на Gateway: `springdoc.swagger-ui.urls` + маршруты `/<service>/v3/api-docs` с `RewritePath` | T-012 |
| `RewritePath` | фильтр Gateway: переписывает путь перед проксированием (module_06:1505-1506) | T-012 |
| `X-Forwarded-*` / `trusted-proxies` | заголовки с исходным хостом и портом; в Gateway 4.3.5 их фильтр создаётся только при заданном `trusted-proxies` | T-012 |
| Проба с HTTP-заглушкой | временный бэкенд в тесте, чтобы увидеть, какие заголовки реально доходят до сервиса | T-012 |
| dummy `matches` (защита по времени) | при неизвестном логине всё равно сверить пароль с фиктивным хэшем, чтобы время ответа не выдавало существование логина | T-013 |
| Перечисление пользователей (user enumeration) | атака: по разнице ответов или времени узнать, какие логины существуют; защита — одинаковые 401 и одинаковое время | T-013 |
| BCrypt и 72 байта | BCrypt учитывает только первые 72 байта пароля; поэтому `@MaxUtf8Bytes(72)` на регистрации | T-013 |
| `HandlerMethodArgumentResolver` | заполняет параметр метода контроллера (здесь `AuthenticatedUser` из JWT); выполняется до `@PreAuthorize` | T-013 |
| `ExceptionTranslationFilter` | фильтр Security: превращает `AuthenticationException` в вызов entry point (401), `AccessDeniedException` — в 403 | T-013 |
| `forward-headers-strategy: framework` | Boot регистрирует `ForwardedHeaderFilter`: `Location` и ссылки строятся от `X-Forwarded-Host/Port` | T-013 |
| Тест на прод-конфиге | `@SpringBootTest` без тестовой security-конфигурации и с настоящими токенами — доказывает, что работает именно боевая настройка | T-013 |
| Ревью-«зонд» | временный тест ревьюера для поведения, которого нет в тестах ветки; после проверки удаляется | T-013 |
| Modify/delete конфликт | одна ветка удалила файл, другая его изменила; git не решает сам, нужен человек | T-013 |
| Пессимистическая блокировка (`PESSIMISTIC_WRITE`) | `SELECT … FOR UPDATE` через `@Lock`: остальные транзакции ждут строку до commit/rollback | T-020 |
| `LOCK_TIMEOUT` (H2) | сколько ждать чужую блокировку; дольше — `CannotAcquireLockException` → 503 `ROOM_BUSY` | T-020 |
| `Retry-After` | заголовок ответа: через сколько секунд повторить запрос | T-020 |
| Идемпотентный POST | повтор с тем же `requestId` возвращает тот же результат и ничего не меняет повторно | T-020 |
| Полуоткрытый интервал `[start, end)` | день выезда не входит в бронь: пересечение — `a.start < b.end and a.end > b.start` | T-020 |
| Rollback-only | после ошибки flush транзакция помечена «только откат»; повтор нужен в новой транзакции | T-020 |
| Самовызов и прокси `@Transactional` | вызов метода внутри того же бина обходит прокси, транзакция не открывается; поэтому отдельный бин `ReservationTransactions` | T-020 |
| `ExecutorService` + `CountDownLatch` | тест гонки: N задач ждут общий «стартовый пистолет» `countDown()` и стартуют одновременно | T-020 |
| `times_booked` | счётчик бронирований номера: +1 на confirm, −1 (не ниже 0) на release, под той же блокировкой | T-020 |
| Native-запрос / SQL-агрегат | `@Query(nativeQuery = true)` с `SUM`, `GROUP BY`: считать в БД, а не в памяти | T-020 |
| JPQL-проекция `select new …` | запрос сразу собирает DTO (record) вместо сущностей | T-020 |
| `idleRooms` / анти-топ | номера без занятых ночей в периоде (только `available = true`); кандидаты на «простой» | T-020 |
