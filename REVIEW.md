# Ревью T-012 — `feat/gateway-errors-docs` @ 8b5a9ef

## Итог
Сливать после правок: F1 (X-Forwarded не работает, комментарий в yml неверен) и разрешения конфликта с `feat/feign-resilience`. Критерий 2 («обе спецификации») полностью закроется, только когда hotel-service откроет `/v3/api-docs` (F2, это вне границ T-012).

База `origin/feat/wave1` @ a638a81 — merge-base совпадает. Коммиты: 9e3f6a5 (tracing + X-Trace-Id), c1eed8d (ErrorDto), 8b5a9ef (Swagger-агрегатор).

## Сборка
- Окружение: JDK 17 в контейнере не было (только 21). Поставил `apt-get install openjdk-17-jdk-headless` → `openjdk 17.0.20.1`; Maven 3.9.11.
- `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 mvn -q clean verify` (из корня) → **rc=0**.
- `mvn -q -pl gateway -am clean verify` → **rc=0**.
- `mvn -q spotless:check` → **rc=0**, правок нет.
- Surefire: gateway 54/0/0/0 (run/fail/err/skip), hotel-service 102/0/0/0, booking-service 96/0/0/0, eureka-server 1/0/0/0.
- Тесты gateway по классам: GatewayErrorResponseTest 7, GatewayErrorWebExceptionHandlerTest 4, ApiDocsAggregationTest 5, InternalPathBlockTest 8, InternalPathBlockFilterTest 23, SecurityConfigTest 5, PublicKeyFingerprintTest 1, GatewayApplicationTest 1.
- В выводе `-q` остаются только логи тестов. Последние строки — это логи booking-service: ожидаемые стектрейсы из негативных тестов, затем `INFO ... Found @SpringBootConfiguration ru.mifi.hotelbooking.booking.BookingServiceApplication`. Ошибок Maven нет.

## Критерии приёмки
| № | Критерий | Статус | Доказательство |
|---|---|---|---|
| 1 | `mvn -q -pl gateway -am clean verify` зелёный | выполнен | rc=0 под JDK 17.0.20.1 (см. «Сборка») |
| 2a | `curl -i :8080/api/hotels` без токена → 401, тело `ErrorDto`, `X-Trace-Id` | выполнен (тестом и пробой, полный стенд не поднимал) | `GatewayErrorResponseTest.java:43` проверяет статус, `WWW-Authenticate: Bearer`, `ErrorDto`, `traceId` == заголовку, `fieldErrors` = null. Проба: битый токен → 401 `{"error":"UNAUTHORIZED","message":"Invalid or expired token",...,"traceId":...}` |
| 2b | в логе Gateway тот же traceId | выполнен | Лог сборки: `INFO [gateway,6ae2455de4b19b3135efe6a0f4b6775b,35efe6a0f4b6775b] ... TraceIdWebFilter : GET /api/hotels -> 401`. Тест сверяет заголовок с телом, а лог пишется тем же observation scope (`TraceIdWebFilter.java:72-82`) |
| 2c | `/swagger-ui.html` показывает обе спецификации | **частично** | Gateway-часть готова: `/v3/api-docs/swagger-config` → `urls` = booking-service и hotel-service (`ApiDocsAggregationTest.java:270`, проба). Маршруты docs без токена проходят Security (тесты :291, :304). Но hotel-service требует токен на `/v3/api-docs` (F2): спецификация Hotel в UI не загрузится (401). Booking закрывает это в `feat/booking-auth` |

Пункты «Что сделать»:
| № | Пункт | Статус | Доказательство |
|---|---|---|---|
| 1 | `ErrorDto` + реактивные entry point (401 + `WWW-Authenticate: Bearer`) и access denied handler (403) | выполнен | `ErrorDto.java` совпадает с errors.md поле в поле, `@JsonInclude(NON_NULL)`. `SecurityConfig.java:55-65`: обработчики подключены и в `exceptionHandling`, и в `oauth2ResourceServer`. 403 проверен только unit-тестом (`GatewayErrorWebExceptionHandlerTest.java:76`): ролей Gateway не проверяет, в цепочке 403 недостижим |
| 2 | `ErrorWebExceptionHandler`: 404 / 503 / 500, INTERNAL → 404 `ErrorDto`, firewall `//` → 400 `ErrorDto` | выполнен | `@Order(-2)` < Boot default (-1). Тесты `GatewayErrorResponseTest` :90 (404), :104 (INTERNAL 404), :126 (503, без имени сервиса в message), :141 (400 + X-Trace-Id). Unit-тесты: 500 без деталей, ConnectException → 503 |
| 3 | actuator, brave, `probability=1.0`, `context-propagation=auto`, шаблон ADR-008; `X-Trace-Id` WebFilter раньше Security через `beforeCommit`; `ErrorDto.traceId` = тот же id | выполнен | `application.yml:8-9, 51-58`. `TraceIdWebFilter.java:37` (order −101 < −100), `beforeCommit` :56. Проба: `traceparent` к сервису несёт тот же traceId, что и `X-Trace-Id` в ответе. Свой `X-Trace-Id` сервиса Gateway перезаписывает своим (`set`) |
| 4 | springdoc webflux-ui 2.8.x, маршруты docs с `RewritePath`, `swagger-ui.urls`, открытые пути | выполнен; есть замечания F1, F5 | `pom.xml` springdoc 2.8.17. `application.yml:33-44, 60-66`. `SecurityConfig.java:27-35`. Проба: бэкенд получил `PATH=/v3/api-docs` |
| 5 | Тесты `WebTestClient` по списку | выполнен | Все пять сценариев есть (ссылки выше). AAA соблюдён, `@DisplayName` по-русски, `@ActiveProfiles("test")`, `eureka.client.enabled=false`, порт случайный |

## Findings
| № | Место (файл:строка) | Утверждение / ожидание (источник) | Факт | Критичность | Как исправить |
|---|---|---|---|---|---|
| F1 | `gateway/src/main/resources/application.yml:19-23` | Комментарий: «Gateway вывел бы X-Forwarded-Prefix… сервис с forward-headers подставил бы его в servers». Отсюда ожидание: Gateway шлёт `X-Forwarded-Host/Proto/Port`, и сервисы за Gateway строят ссылки на `:8080`. На это же рассчитывает `feat/booking-auth` (`forward-headers-strategy: framework`, «Location за Gateway — адрес Gateway») | В Spring Cloud Gateway 4.3.5 бин `XForwardedHeadersFilter` создаётся только при условии `TrustedProxies$XForwardedTrustedProxiesCondition` = `OnPropertyEnabled` **и** `OnTrustedProxiesNotEmpty`. `spring.cloud.gateway.server.webflux.trusted-proxies` не задан, поэтому фильтра нет. Временный тест с HTTP-заглушкой вместо сервиса: на `/hotel-service/v3/api-docs` и на `/api/hotels` бэкенд получил только `host=127.0.0.1:<порт сервиса>`, `traceparent`, `authorization`, **ни одного `X-Forwarded-*`**. Значит, `prefix-enabled: false` ничего не делает, а комментарий верен только для старых версий Gateway. Последствия: `servers` в спецификациях и `Location` от Booking указывают на адрес инстанса (`:8081/:8082`), а не на `:8080`; «Try it out» в Swagger UI на `:8080` уходит мимо Gateway (CORS / обход ранней проверки) | портит | Задать `spring.cloud.gateway.server.webflux.trusted-proxies` (для учебного стенда — regex localhost/подсети) и оставить `prefix-enabled: false`. Добавить тест с заглушкой: бэкенд получает `X-Forwarded-Host`, но не `X-Forwarded-Prefix`. Как альтернатива в модулях сервисов (вне T-012): относительный `servers: [{url: "/"}]` в `OpenApiConfig`. Комментарий в yml исправить |
| F2 | `hotel-service/src/main/java/ru/mifi/hotelbooking/hotel/config/SecurityConfig.java:38-44` (вне границ T-012) | security.md «Открытые пути»: «все сервисы — `/v3/api-docs/**`, `/swagger-ui/**`…» | Открыт только `/actuator/health/**`; `/v3/api-docs` требует токен. Ни в одной ветке на origin hotel его не открывает (`git grep api-docs` по SecurityConfig hotel во всех `origin/*` пусто). Даже `ApiDocsIntegrationTest` hotel ходит `.with(user())`. Агрегатор получит 401 → Hotel в Swagger UI не загрузится | блокирует критерий 2c (не слияние T-012) | Оркестратору: поручить hotel-тикету (T-020 или отдельному) permitAll для путей документации + тест без токена, как `SecurityConfigTest.java:152` в `feat/booking-auth` |
| F3 | `gateway/src/main/resources/application.yml:56-58` | ADR-008: «шаблон лога `%5p [${spring.application.name:},%X{traceId:-},%X{spanId:-}]`» | Boot 3.5 сам добавляет имя приложения и блок correlation, поэтому строка дублируется: `INFO [gateway,6ae…,35ef…] 945 --- [gateway] [parallel-2] [6ae…-35ef…] …`, а без трассы — пустые `[ ]` | косметика | `logging.include-application-name: false`, `logging.pattern.correlation: ""`. Так уже сделано в `feat/feign-resilience`: при разрешении конфликта взять его блок `logging` |
| F4 | `GatewayErrorWebExceptionHandler.java:68` | errors.md: `BAD_REQUEST` — код статуса 400; «Новые коды — только через правку контракта» | Любой прочий 4xx (406, 413, 414…) получает `error=BAD_REQUEST` при другом `status`. 504 (тайм-аут ответа сервиса) получает `INTERNAL_ERROR` со статусом 504 и пишется в лог как ERROR | косметика | Зафиксировать в контракте, какой код у прочих 4xx и у 504 на Gateway (например, `GATEWAY_TIMEOUT`), или явно оговорить, что действует правило «по классу статуса». Сейчас это молчаливое расширение контракта |
| F5 | `SecurityConfig.java:28-29` / actuator по умолчанию | security.md: `/actuator/info` и `/actuator/health/**` открыты; errors.md: ошибки Gateway — `ErrorDto` | Проба: `/actuator/info` → 404 `ErrorDto` (эндпойнт не выставлен). `/actuator/health/liveness` → **404 с пустым телом**: actuator сам возвращает 404, это не исключение, поэтому `ErrorWebExceptionHandler` его не видит | косметика | `management.endpoints.web.exposure.include: health,info` (и при желании `management.endpoint.health.probes.enabled: true`) — тогда пути из контракта реально отвечают |
| F6 | `TraceIdWebFilter.java:66-84` | Конвенции: класс — одна ответственность | Фильтр ставит заголовок **и** пишет access-лог INFO на каждый запрос, включая health-пробы | косметика | Вынести access-лог в отдельный WebFilter или понизить его уровень для `/actuator/**`. Не блокирует |
| F7 | контракты (для оркестратора) | ADR-008: «`X-Trace-Id` … (глобальный фильтр Gateway)»; security.md v1: «`WebFilter` … `GlobalFilter` не подходит» | Реализация следует security.md v1, и это правильно (ADR старее). ADR-008 стоит поправить | косметика (документы) | Обновить ADR-008 |
| F8 | контракты (для оркестратора) | security.md: INTERNAL-пути → 404 «с нормализацией регистра и слэшей» | `//` отбрасывает `StrictServerWebExchangeFirewall` → 400 `BAD_REQUEST` (так было уже в wave1, `InternalPathBlockTest.java:59`; тикет допускает 400). Наружу путь всё равно не проходит | косметика (документы) | Оговорить в security.md: `//` → 400 от firewall |

## Совместимость с соседними ветками
| Ветка | Конфликты | Комментарий |
|---|---|---|
| `feat/feign-resilience` (T-005) | **да**: `gateway/pom.xml`, `gateway/src/main/resources/application.yml` (`git merge --no-commit --no-ff`, затем `--abort`) | Обе ветки добавляют одно и то же: `spring-boot-starter-actuator`, `micrometer-tracing-bridge-brave`, `spring.reactor.context-propagation`, `management.tracing`, `logging.pattern.level`. Разрешение механическое: зависимости по одному разу. В yml — объединение: маршруты docs, `x-forwarded`, `springdoc` из T-012 плюс блок `logging` из T-005 (он заодно закрывает F3). Java-классов в gateway T-005 не добавляет, дублей бинов нет. После слияния прогнать `mvn -pl gateway verify` |
| `feat/booking-auth` (T-013) | нет (слияние прошло чисто) | Gateway не трогает. Её `forward-headers-strategy: framework` и открытый `/v3/api-docs` рассчитаны на этот агрегатор; поле `servers`/`Location` заработает на `:8080` только после F1 |
| `feat/hotel-reservations` (T-020) | — | Ветки нет на origin, слияние пропущено. От неё (или от отдельного hotel-тикета) зависит F2 |

## Проверено и верно
- Границы: дифф затрагивает только `gateway/**` (15 файлов). Родительский `pom.xml` и другие модули не тронуты (`git diff --stat origin/feat/wave1...HEAD -- . ':!gateway'` пуст). Новые зависимости — ровно названные в тикете/ADR: actuator, brave, springdoc-webflux-ui 2.8.17. `context-propagation` пришла транзитивно: MDC в логе заполнен.
- Порядок фильтров: `TraceIdWebFilter` −101 < `WebFilterChainProxy` −100 (константа `WebFluxSecurityConfiguration`). `X-Trace-Id` есть на 200, 400 (firewall), 401, 404 (без маршрута, INTERNAL, actuator), 405, 503 — по тестам и пробе.
- `ErrorDto.traceId` == `X-Trace-Id` == traceId в `traceparent` к сервису (проба: `6ae245bc…` в обоих местах).
- 401: и без токена, и с битым/мусорным токеном — `ErrorDto` + `WWW-Authenticate: Bearer`. Причина отказа декодера наружу не уходит. 500 — `message="Unexpected error"`, детали только в лог ERROR. 503 не раскрывает имя сервиса.
- `FirewallRejectedHandler` реально подхватывается `WebFluxSecurityConfiguration` (тест :141 зелёный).
- Открытые пути совпадают с security.md для Gateway: `POST /api/auth/**`, health, info, `/v3/api-docs/**`, `/swagger-ui/**`, `/swagger-ui.html`, `/<service>/v3/api-docs` (точное совпадение; `/hotel-service/v3/api-docs/x` → 401). `/actuator/env`, `/actuator/gateway/routes` → 401. Неизвестный путь без токена → 401 (Security раньше маршрутизации — по контракту).
- `swagger-config` содержит только две спецификации сервисов. Собственная пустая спецификация Gateway в выпадающий список не попадает.
- `InternalPathBlockFilter` теперь отдаёт 404 через `ResponseStatusException` → единый `ErrorDto`. Все 23 + 8 прежних тестов блока зелёные.
- Имя свойства `spring.cloud.gateway.server.webflux.x-forwarded.prefix-enabled` существует в метаданных 4.3.5 (проблема F1 — в условии создания бина, не в имени).
- Javadoc-утверждения сверены: DefaultErrorWebExceptionHandler — `@Order(-1)` (Boot 3.5), Security WebFilter — −100.
- Временные пробы (тест с HTTP-заглушкой) удалены, в коммит не попали.
