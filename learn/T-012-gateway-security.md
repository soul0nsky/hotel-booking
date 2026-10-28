# T-012 — Gateway: ErrorDto на 401/403/404/503, X-Trace-Id WebFilter, агрегатор Swagger: разбор

> Тикет: `work/tasks/T-012-gateway-security.md` · Исполнитель: облачная сессия Claude Code (opus), cloud ·
> Коммит в main: ещё не в `main`; ветка `feat/gateway-errors-docs` @ `8b5a9ef` слита в `feat/wave2` коммитом
> `1f6e53e merge feat/gateway-errors-docs` · Дата: 2026-10-28

Ссылки даны по коду ветки `origin/feat/gateway-errors-docs`. Префикс
`gateway/src/main/java/ru/mifi/hotelbooking/gateway/` сокращён до `gateway/…`. Разбор опирается на T-003
(маршруты `lb://`, `InternalPathBlockFilter`) и T-005 (traceId в логах).

## Что сделано

| Файл | Что это | Зачем |
|---|---|---|
| `gateway/…/filter/TraceIdWebFilter.java:28-105` | `WebFilter` с порядком −101: кладёт traceId в атрибут обмена и ставит `X-Trace-Id` через `beforeCommit` | заголовок есть на любом ответе, включая 401 от Security и 404 без маршрута |
| `gateway/…/exception/ErrorDto.java:8-16` | record единого формата ошибки (копия контракта `errors.md`) | критерий 12: один формат на все ошибки |
| `gateway/…/exception/ErrorResponseWriter.java:19-50` | один класс, который пишет `ErrorDto` в реактивный ответ | 401, 400 firewall и 404/503/500 пишутся одним кодом, формат не расходится |
| `gateway/…/exception/ErrorDtoAuthenticationEntryPoint.java:16-34` | `ServerAuthenticationEntryPoint`: 401 + `WWW-Authenticate: Bearer` | нет токена или он битый → понятный 401 вместо пустого ответа |
| `gateway/…/exception/ErrorDtoAccessDeniedHandler.java` | `ServerAccessDeniedHandler`: 403 | формат на случай, если в Gateway появятся правила по ролям |
| `gateway/…/exception/FirewallRejectedHandler.java:15-29` | `ServerExchangeRejectedHandler`: 400 `BAD_REQUEST` | `//` в пути отвергает firewall Security; раньше ответ был пустым |
| `gateway/…/exception/GatewayErrorWebExceptionHandler.java:20-92` | `ErrorWebExceptionHandler` с `@Order(-2)` | 404 без маршрута, 503 без инстанса, 500 на остальное — всё в `ErrorDto` |
| `gateway/…/filter/InternalPathBlockFilter.java` (+3/−2) | вместо пустого 404 — `Mono.error(new ResponseStatusException(NOT_FOUND))` | INTERNAL-блок отвечает тем же телом, что и «нет маршрута» |
| `gateway/…/config/SecurityConfig.java:27-66` | открытые пути документации и health, обработчики в `exceptionHandling` и `oauth2ResourceServer` | Swagger без токена, единые 401/403 |
| `gateway/src/main/resources/application.yml:15-66` | маршруты `*-docs` с `RewritePath`, `springdoc.swagger-ui.urls`, tracing, `x-forwarded.prefix-enabled: false` | одна страница Swagger UI на `:8080` для двух сервисов |
| `gateway/pom.xml` | actuator, `micrometer-tracing-bridge-brave`, `springdoc-openapi-starter-webflux-ui` 2.8.17 | трассировка и UI документации |
| `gateway/src/test/java/…/exception/GatewayErrorResponseTest.java` | 7 сквозных тестов `WebTestClient` | 401, битый токен, 404, INTERNAL 404, 503, 400 firewall: везде `ErrorDto` и `traceId == X-Trace-Id` |
| `…/GatewayErrorWebExceptionHandlerTest.java`, `…/config/ApiDocsAggregationTest.java` | unit-тесты обработчика (4) и тесты агрегатора (5) | 500 без деталей, `ConnectException` → 503; docs открыты без токена |

## Зачем

- Требование ТЗ: `session_work.md:35` — «API Gateway (Spring Cloud Gateway) — шлюз, осуществляющий маршрутизацию
  запросов, прокси-передачу JWT в backend-сервисы, проверку доступа на входе и/или на сервисах согласно выбранной схеме».
- Требование ТЗ: `session_work.md:166` — «Swagger/OpenAPI-документация».
- Требование ТЗ: `session_work.md:105` — сквозная корреляция и логирование ключевых шагов с идентификатором.
- Критерий рубрики: №5 — уровень 5 (5 баллов) «Маршрутизация через Gateway с фильтрами безопасности и трассировкой запросов».
- Критерий рубрики: №12 — уровень 2 «Прозрачные исключения, единый ErrorDTO, корректные статусы кодов API».
- Критерий рубрики: №13 — уровень 2 «…корреляция запросов (traceId)».

## Как работает

### Где в цепочке Gateway рождается каждый ответ

```
запрос
  │
  ▼  WebFilter-ы (по возрастанию order)
  ├─ TraceIdWebFilter (−101)  ── берёт traceId, вешает beforeCommit → X-Trace-Id
  ├─ WebFilterChainProxy Spring Security (−100)
  │     ├─ firewall: "//" в пути ─────────────▶ FirewallRejectedHandler → 400 ErrorDto
  │     ├─ нет/битый токен ───────────────────▶ ErrorDtoAuthenticationEntryPoint → 401 ErrorDto
  │     └─ ok
  ▼
  RoutePredicateHandlerMapping: маршрут найден?
  │     └─ нет ─────▶ ResponseStatusException(404) ─┐
  ▼                                                  │
  GlobalFilter-ы (только на найденном маршруте)       │
  ├─ InternalPathBlockFilter: /release, /confirm-… ──▶ 404 ─┤
  └─ LoadBalancer lb://… : нет инстанса ─────────────▶ 503 ─┤
  ▼                                                  ▼
  сервис (200/4xx/5xx отдаёт сам)       GatewayErrorWebExceptionHandler (@Order −2) → ErrorDto
```

Главная идея: ответ могут написать пять разных участников. Поэтому заголовок ставится не «где-то по дороге»,
а в момент фиксации ответа (`beforeCommit`), а тело ошибки пишет один общий `ErrorResponseWriter`.

### X-Trace-Id: почему WebFilter, а не GlobalFilter

`gateway/…/filter/TraceIdWebFilter.java:47-59`:

```java
@Override
public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
  return Mono.deferContextual(
      context -> {
        Observation observation = context.getOrDefault(ObservationThreadLocalAccessor.KEY, null);
        String traceId = withObservationScope(observation, this::currentTraceId);
        if (traceId != null) {
          exchange.getAttributes().put(TRACE_ID_ATTRIBUTE, traceId);
        }
        exchange.getResponse().beforeCommit(() -> onBeforeCommit(exchange, observation, traceId));
        return chain.filter(exchange);
      });
}
```

- `GlobalFilter` (как `InternalPathBlockFilter` из T-003) работает только для запроса, который нашёл маршрут.
  На 401 от Security и на 404 «нет маршрута» он не вызывается вовсе.
- `WebFilter` с `ORDER = -101` (`:37`) стоит раньше `WebFilterChainProxy` Spring Security (−100), то есть видит каждый запрос.
- `Mono.deferContextual` достаёт из Reactor-контекста observation HTTP-запроса. В реактивном коде нельзя
  надеяться на ThreadLocal: следующий шаг может выполниться на другом потоке. Поэтому `withObservationScope`
  (`:97-104`) временно открывает scope, и тогда `tracer.currentSpan()` и MDC работают.
- Тот же traceId кладётся в атрибут обмена. `ErrorResponseWriter` берёт его оттуда в поле `ErrorDto.traceId`
  (`ErrorResponseWriter.java:37`), поэтому заголовок и тело совпадают.

### ErrorWebExceptionHandler и порядок −2

`gateway/…/exception/GatewayErrorWebExceptionHandler.java:32-56`:

```java
@Override
public Mono<Void> handle(ServerWebExchange exchange, Throwable exception) {
  if (exchange.getResponse().isCommitted()) {
    return Mono.error(exception);
  }
  HttpStatus status = resolveStatus(exception);
  ...
  return errorResponseWriter.write(exchange, status, errorCode(status), message(status));
}

private static HttpStatus resolveStatus(Throwable exception) {
  if (exception instanceof ResponseStatusException statusException) { ... }
  if (NestedExceptionUtils.getMostSpecificCause(exception) instanceof ConnectException) {
    return HttpStatus.SERVICE_UNAVAILABLE;
  }
  return HttpStatus.INTERNAL_SERVER_ERROR;
}
```

В WebFlux нет `@RestControllerAdvice` для ошибок маршрутизации: контроллеров в Gateway нет, ошибки возникают
в фильтрах. Их ловит цепочка бинов `ErrorWebExceptionHandler`. У стандартного обработчика Boot порядок −1;
`@Order(-2)` ставит наш раньше, иначе клиент получил бы whitelabel-JSON Boot (`:15-21`). Для 500 наружу уходит
только `"Unexpected error"`, детали пишутся в лог ERROR (`:86-87`). Для 503 сообщение
`"Service temporarily unavailable"` без имени сервиса (тест `GatewayErrorResponseTest.java:136`).

### 401 от двух разных мест Security

`gateway/…/config/SecurityConfig.java:55-65`:

```java
.exceptionHandling(
    exceptions ->
        exceptions
            .authenticationEntryPoint(authenticationEntryPoint)
            .accessDeniedHandler(accessDeniedHandler))
// У Resource Server свой entry point для битого токена — без этого 401 придёт без тела.
.oauth2ResourceServer(
    rs ->
        rs.jwt(jwt -> {})
            .authenticationEntryPoint(authenticationEntryPoint)
            .accessDeniedHandler(accessDeniedHandler))
```

«Нет токена» обрабатывает `exceptionHandling`, а «токен есть, но подпись или срок не те» — свой entry point
Resource Server. Если подключить обработчик только в одно место, один из двух случаев вернёт пустой 401.
Поэтому тест с битой подписью есть отдельно (`GatewayErrorResponseTest.java:64-86`). Причину отказа декодера
наружу не отдаём (`ErrorDtoAuthenticationEntryPoint.java:12-14, 28-31`).

### Агрегатор Swagger

`gateway/src/main/resources/application.yml:33-44, 60-66`:

```yaml
- id: hotel-service-docs
  uri: lb://hotel-service
  predicates:
    - Path=/hotel-service/v3/api-docs
  filters:
    - RewritePath=/hotel-service/v3/api-docs, /v3/api-docs
...
springdoc:
  swagger-ui:
    urls:
      - name: hotel-service
        url: /hotel-service/v3/api-docs
```

Браузер открывает `http://localhost:8080/swagger-ui.html`. UI читает список `urls` и запрашивает
`/hotel-service/v3/api-docs` у Gateway. Маршрут с фильтром `RewritePath` отправляет его в
`lb://hotel-service` по пути `/v3/api-docs`. Пути документации открыты без токена (`SecurityConfig.java:27-35`),
и сервисы тоже должны их открыть: это сделали T-013 и T-020.

### Что происходит при ошибке (сводка)

| Ситуация | Кто отвечает | Ответ |
|---|---|---|
| `GET /api/hotels` без токена | entry point | 401 `UNAUTHORIZED`, `WWW-Authenticate: Bearer`, `X-Trace-Id` |
| токен с битой подписью | entry point Resource Server | 401 `"Invalid or expired token"` |
| `/api/unknown` с токеном | обработчик (−2) | 404 `NOT_FOUND` |
| `POST /api/rooms/1/release` с токеном | `InternalPathBlockFilter` → обработчик | 404 `NOT_FOUND` |
| `/api/rooms/1`, Hotel не запущен | LoadBalancer → обработчик | 503 `SERVICE_UNAVAILABLE` |
| `//api/hotels` | firewall | 400 `BAD_REQUEST` |

### Связь с курсом

- `module_06:1491-1493, :1505-1506`: Route = id + URI + предикаты + фильтры. `RewritePath` есть в списке фильтров
  лекции. Маршруты `*-docs` — тот самый «Path-предикат + RewritePath».
- `module_06:1480-1485`: Gateway Server WebFlux — реактивный, на Netty. Поэтому здесь `ServerHttpSecurity`,
  `WebFilter`, `Mono<Void>`, а не сервлетные `HttpSecurity` и `Filter`.
- `module_06:1507`: `lb://SERVICE-NAME` + LoadBalancer; 503 возникает, когда в реестре нет инстанса.
- `module_05:94-110`: 401 — «не аутентифицирован», 403 — «прав не хватает»; Gateway отдаёт ровно эти коды.
- `module_05:337-363`: путь запроса через цепочку фильтров и важность их порядка. Здесь та же идея в реактивном
  виде: `order = -101` против −100 у Security.
- `module_04:657-763`: springdoc, Swagger UI по `/swagger-ui.html` или `/swagger-ui/index.html`. В Gateway — вариант
  `springdoc-openapi-starter-webflux-ui` (не `-webmvc-ui`), потому что Gateway реактивный.
- `module_04:460-500`: в MVC ошибки собирает `@ControllerAdvice` + `@ExceptionHandler`. В Gateway контроллеров
  нет, поэтому вместо них `ErrorWebExceptionHandler`.

## Решения агента

| Решение | Альтернативы | Почему так |
|---|---|---|
| `X-Trace-Id` в `WebFilter` с порядком −101 | `GlobalFilter` (как просил ADR-008) | `GlobalFilter` не видит 401 и 404 без маршрута; верно по `security.md` v1, ADR старее (F7 ревью) |
| Заголовок через `response.beforeCommit(...)` | ставить сразу в фильтре | ответ потом может перезаписать сервис, Security или обработчик; `beforeCommit` срабатывает последним. Свой `X-Trace-Id` сервиса Gateway перезаписывает своим |
| Один `ErrorResponseWriter` на всех | писать JSON в каждом обработчике | DRY: формат один, менять в одном месте |
| `InternalPathBlockFilter` бросает `ResponseStatusException` | писать 404 сам | тело формирует тот же обработчик, что и для «нет маршрута» |
| `ConnectException` → 503 | 500 | для клиента «инстанс есть, но не отвечает» — то же «сервис недоступен» |
| Прочие 4xx → `BAD_REQUEST`, прочие 5xx → `INTERNAL_ERROR` | новые коды | в контракте других кодов нет; ревью отметило это как молчаливое расширение (F4) |
| `x-forwarded.prefix-enabled: false` | префикс включён | иначе `/hotel-service` попал бы в `servers` спецификации; ревью показало, что фильтр X-Forwarded в 4.3.5 вообще не создаётся (F1) |
| Тесты `WebTestClient` на случайном порту с `@AutoConfigureObservability` | моки | без observability в тестах трассировка выключена и `traceId` был бы `null` |

## Что поймал ревью

Ревью: облачная сессия, opus medium, `review/gateway-errors-docs` @ `1758706`. Итог: «сливать после правок».

| Finding | Как исправлено |
|---|---|
| F1 (портит) — в Spring Cloud Gateway 4.3.5 бин `XForwardedHeadersFilter` создаётся, только если задан `spring.cloud.gateway.server.webflux.trusted-proxies`. Его нет, поэтому сервисы не получают `X-Forwarded-*`, и `servers`/`Location` указывают на `:8081/:8082`. Комментарий в yml неверен для этой версии | по логу — «правка при слиянии волны 2»; в `feat/wave2` `trusted-proxies` ещё не задан: **не закрыто** |
| F2 (блокирует критерий 2c) — hotel-service требует токен на `/v3/api-docs`, спецификация Hotel в UI не загрузится | закрыто в T-020: `hotel-service/…/config/SecurityConfig.java:30-32` открывает пути документации |
| F3 — Boot 3.5 сам печатает имя приложения и correlation, traceId в строке лога дублируется | закрыто при слиянии `8459624`: взят блок `logging` из T-005 (`include-application-name: false`, `correlation: ""`) |
| F4 — прочие 4xx получают `BAD_REQUEST`, 504 получает `INTERNAL_ERROR` | открыто, в контракт `errors.md` |
| F5 — `/actuator/info` не выставлен, `/actuator/health/liveness` → 404 с пустым телом | по логу — правка при слиянии; в `feat/wave2` у Gateway нет `exposure.include`: **не закрыто** |
| F6 — `TraceIdWebFilter` и ставит заголовок, и пишет access-лог (две ответственности) | открыто, аудит T-090 |
| F7 — ADR-008 говорит «глобальный фильтр», `security.md` — `WebFilter` | открыто, поправить ADR-008 |
| F8 — `//` даёт 400 от firewall, а контракт ждёт 404 | открыто, оговорить в `security.md` |

## Оркестрация в этом тикете

- **Облачная сессия по умолчанию** (`model: cloud-default`), одна из четырёх параллельных сессий волны 2.
  Ветка от общей базы `feat/wave1` @ `a638a81`, границы — только `gateway/**`.
- **Заморозка контракта.** Формат `ErrorDto` и список открытых путей взяты из `errors.md`/`security.md`. Это
  позволило T-013 и T-020 параллельно открыть `/v3/api-docs` у себя под агрегатор, которого ещё не было.
- **Независимое ревью облаком** (effort medium). Ценная техника этого ревью — временный тест с HTTP-заглушкой
  вместо сервиса: он показал, какие заголовки реально доходят до бэкенда (F1). Чтение кода и комментария
  такого не выявило бы: имя свойства существует, а бин не создаётся из-за условия. Временные пробы удалены
  и в коммит не попали.
- **Пробное слияние волны** нашло конфликт с T-005 в `gateway/pom.xml` и `application.yml`. Обе ветки добавили
  одни и те же зависимости трассировки — пересечение зон, о котором сказано в разборе T-005.
- **Гейт Spotless** — `rc=0`. Ревьюер поставил JDK 17, как и в остальных ревью (урок T-001).
- **Что было бы лучше.** В T-005 и T-012 одинаковые пункты про трассировку в Gateway: зону стоило отдать одному
  тикету. Решения «правка при слиянии» (F1, F5) остались несделанными в `feat/wave2`, хотя F3 закрыли. Нужен
  явный чек-лист merge-коммита.

## Проверь себя

1. Почему заголовок `X-Trace-Id` нельзя ставить в `GlobalFilter`? Назови два ответа, на которых его тогда не будет.
2. Что получит клиент, если убрать `@Order(-2)` у `GatewayErrorWebExceptionHandler`?
3. Что будет, если подключить `ErrorDtoAuthenticationEntryPoint` только в `exceptionHandling`, но не в `oauth2ResourceServer`?
4. Как запрос `GET :8080/hotel-service/v3/api-docs` превращается в запрос к Hotel? Какие два механизма Gateway участвуют?
5. (в стиле итогового теста) Какой компонент маршрута Spring Cloud Gateway изменяет запрос, например переписывает путь
   или добавляет заголовок?
   - а) Predicate
   - б) Route ID
   - в) Filter
   - г) DiscoveryClient

<details><summary>Ответы</summary>

1. `GlobalFilter` вызывается только после того, как найден маршрут. На 401 от Security (она раньше
   маршрутизации) и на 404 «нет маршрута» он не выполняется, и заголовка не будет.
2. Первым сработает стандартный `DefaultErrorWebExceptionHandler` Boot (−1). Клиент получит его JSON
   (`timestamp`, `path`, `status`, `error`, `requestId`) вместо `ErrorDto` контракта.
3. «Нет токена» даст `ErrorDto`, а битый или просроченный токен — 401 стандартного entry point Resource Server
   без тела `ErrorDto`.
4. Предикат `Path=/hotel-service/v3/api-docs` выбирает маршрут `hotel-service-docs`; фильтр `RewritePath`
   меняет путь на `/v3/api-docs`; `uri: lb://hotel-service` через LoadBalancer и Eureka выбирает инстанс.
5. в) Filter (`module_06:1491-1493, :1505-1506`; `RewritePath`, `AddRequestHeader` — фильтры).
</details>
