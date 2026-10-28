# T-005 — Feign Booking→Hotel с сервисным токеном, Resilience4J и сквозным traceId: разбор

> Тикет: `work/tasks/T-005-feign-resilience-tracing.md` · Исполнитель: облачная сессия Claude Code (opus), cloud ·
> Коммит в main: ещё не в `main`; ветка `feat/feign-resilience` @ `58885a6` слита в `feat/wave2` merge-коммитом
> `8459624 chore: merge feat/feign-resilience into integ/wave2` · Дата: 2026-10-28

Ссылки `файл:строка` даны по коду ветки `origin/feat/feign-resilience`. Префикс
`booking-service/src/main/java/ru/mifi/hotelbooking/booking/` сокращён до `booking/…`.

## Что сделано

| Файл | Что это | Зачем |
|---|---|---|
| `booking/client/HotelClient.java:23` | `@FeignClient(name = "hotel-service")`: интерфейс с тремя методами Hotel | декларативный HTTP-клиент, адрес Hotel берётся из Eureka по имени |
| `booking/config/FeignConfig.java:8-10` | `@EnableFeignClients(basePackageClasses = HotelClient.class)` | включает Feign; вынесено из класса приложения, чтобы `@WebMvcTest` не поднимал клиентов |
| `booking/config/HotelFeignConfig.java:12-19` | `RequestInterceptor`: заголовок `Authorization: Bearer <сервисный токен>` | Hotel пускает на INTERNAL-пути только роль `SERVICE` (ADR-003) |
| `booking/security/ServiceTokenProvider.java:42-63` | выпуск и кэш сервисного JWT (`sub=booking-service`, `roles=[SERVICE]`, 5 минут) | не подписывать токен на каждый вызов; перевыпуск за 30 с до истечения |
| `booking/client/HotelClientAdapter.java:21-39` | интерфейс адаптера: `confirm`, `release`, `recommend`, ключ `attemptKey` | остальной код Booking зависит от интерфейса, а не от Feign (критерий 10) |
| `booking/client/HotelClientAdapterImpl.java:33-77` | `@Retry` + `@CircuitBreaker` на `confirm`/`recommend`, только `@Retry` на `release` | устойчивость вызовов: тайм-аут, ограниченные повторы, «предохранитель» |
| `booking/client/HotelErrorMapper.java:33-59` | перевод `FeignException` в доменные исключения | 409 → конфликт, 404 → «нет номера», 5xx/тайм-аут → «Hotel недоступен» |
| `booking/exception/HotelUnavailableException.java`, `RoomConflictException.java`, `HotelClientException.java` | доменные исключения | по типу исключения Retry и CircuitBreaker решают, повторять ли |
| `booking/exception/GlobalExceptionHandler.java` (+9 строк) | обработчик `CallNotPermittedException` → 503 `HOTEL_UNAVAILABLE` | при открытом breaker клиент получает единый `ErrorDto` |
| `booking/config/ResilienceLoggingConfig.java:21-78` | подписка на события Retry и CircuitBreaker | WARN на каждый повтор, ERROR на исчерпание, WARN на смену состояния |
| `booking-service/src/main/resources/application.yml:43-98` | тайм-ауты Feign, конфиги `resilience4j`, `management.tracing`, шаблон лога | все числа ADR-005 и ADR-008 в одном месте |
| `booking/controller/SpikeController.java:28-34` | `GET /api/bookings/spike-recommend` (SPIKE) | живая проверка цепочки Gateway → Booking → Hotel с одним traceId |
| `gateway/…/application.yml`, `hotel-service/…/application.yml`, оба `pom.xml` | actuator + `micrometer-tracing-bridge-brave`, шаблон лога, `context-propagation: auto` в Gateway | traceId в логах всех трёх сервисов |
| `booking-service/src/test/java/…/client/HotelClientAdapterWireMockTest.java` | 18 тестов на WireMock | доказательство ретраев, тайм-аута, breaker, маппинга и токена |
| `booking-service/src/test/java/…/security/ServiceTokenProviderTest.java` | 2 теста кэша токена | 269 с — тот же токен, 270 с — новый |

## Зачем

- Требование ТЗ: `session_work.md:103` — «Для удалённых вызовов обязательно задать тайм-аут и ограниченное
  число повторов с увеличением интервала между попытками; при исчерпании попыток выполняется компенсация».
- Требование ТЗ: `session_work.md:98` — «Booking Service вызывает Hotel Management Service для подтверждения
  доступности номера… При ошибке или истечении времени ожидания выполняется компенсация…».
- Требование ТЗ: `session_work.md:105` — «Сквозная корреляция: все действия в рамках одного бронирования
  маркируются единым идентификатором…; ключевые шаги процесса логируются с этим идентификатором».
- Требование ТЗ: `session_work.md:138` — release «компенсирующее действие… (INTERNAL). Маршрут не публикуется через Gateway».
- Критерий рубрики: №2 — верхний уровень (5 баллов) «Сага с компенсацией и устойчивость вызовов
  (Retry/Timeout/CircuitBreaker на взаимодействии с Hotel)». T-005 даёт устойчивую часть; сама сага — волна 2 (T-021).
- Критерий рубрики: №5 — уровень 5 «…с фильтрами безопасности и трассировкой запросов» (трассировку даёт этот тикет).
- Критерий рубрики: №13 — уровень 2 «Структурные логи, ключевые события и ошибки, корреляция запросов (traceId)».

## Как работает

### Путь вызова

```
клиент ──GET /api/bookings/spike-recommend──▶ Gateway :8080  (traceId создаётся здесь, traceparent → дальше)
                                                │ lb://booking-service
                                                ▼
                         Booking: SpikeController.spikeRecommend()
                                                │
              HotelClientAdapterImpl.recommend()   ← прокси Spring AOP
                 │ @Retry("hotel")        снаружи: до 3 попыток, паузы 200 → 400 мс
                 │   @CircuitBreaker("hotel")   внутри: считает успехи и сбои, при OPEN не пускает
                 │      call() → HotelClient.recommend()   (Feign)
                 │          RequestInterceptor: Authorization: Bearer <SERVICE JWT>
                 │          feign-micrometer: traceparent с тем же traceId
                 │          connect 1000 мс / read 2000 мс
                 ▼
              lb://hotel-service (Eureka) → Hotel GET /api/rooms/recommend
```

Порядок аспектов важен: Retry снаружи CircuitBreaker (`booking/client/HotelClientAdapterImpl.java:18-21`).
Поэтому каждая попытка Retry учитывается в окне breaker, а когда breaker открыт, Retry получает
`CallNotPermittedException` и не повторяет его: это исключение есть в `ignore-exceptions` (`application.yml:60`).

### Одна попытка и маппинг ошибок

Тело метода адаптера — ровно одна попытка (`booking/client/HotelClientAdapterImpl.java:33-43, 71-77`):

```java
@Override
@Retry(name = HOTEL)
@CircuitBreaker(name = HOTEL)
public ReservationResponse confirm(
    long bookingId, long roomId, LocalDate startDate, LocalDate endDate) {
  String requestId = HotelClientAdapter.attemptKey(bookingId, roomId);
  log.info("hotel confirm-availability room={} requestId={}", roomId, requestId);
  var request = new ConfirmAvailabilityRequest(bookingId, requestId, startDate, endDate);
  return call(
      "confirm-availability", false, () -> hotelClient.confirmAvailability(roomId, request));
}
```

Ключ попытки `"<bookingId>:<roomId>"` строит Booking (`HotelClientAdapter.java:24-26`). Повтор того же вызова
несёт тот же `requestId`, поэтому Hotel ответит как на повтор и не создаст вторую резервацию
(идемпотентность, `session_work.md:104`; сторону Hotel см. разбор T-020).

`HotelErrorMapper` решает, что сбой, а что бизнес-отказ (`booking/client/HotelErrorMapper.java:33-48`):

```java
int status = statusOf(ex);
if (status == NO_STATUS || status >= 500) {
  log.warn("hotel {} unavailable: status={} {}", operation, status, ex.getMessage());
  return new HotelUnavailableException("Hotel service is unavailable", ex);
}
HotelError error = parse(ex);
if (status == HttpStatus.CONFLICT.value()) {
  log.info("hotel {} conflict: {}", operation, error.code());
  return new RoomConflictException(conflictCode(error.code()), error.message());
}
if (status == HttpStatus.NOT_FOUND.value()
    && ErrorCode.ROOM_NOT_FOUND.name().equals(error.code())) {
```

| Ответ Hotel | Исключение | Retry | CircuitBreaker |
|---|---|---|---|
| 5xx, 503 `ROOM_BUSY`, тайм-аут, обрыв, «нет инстанса» (`status = -1`) | `HotelUnavailableException` | да, до 3 попыток | считается сбоем |
| 409 (любой код) | `RoomConflictException` | нет | игнорируется |
| 404 `ROOM_NOT_FOUND`, прочие 4xx | `HotelClientException` | нет | игнорируется |
| breaker OPEN | `CallNotPermittedException` | нет | Hotel не вызывается → 503 `HOTEL_UNAVAILABLE` |

Таблицу задают списки в `application.yml:55-60` (retry) и `:76-78` (circuit breaker):

```yaml
retry-exceptions:
  - ru.mifi.hotelbooking.booking.exception.HotelUnavailableException
ignore-exceptions:
  - ru.mifi.hotelbooking.booking.exception.RoomConflictException
  - ru.mifi.hotelbooking.booking.exception.HotelClientException
  - io.github.resilience4j.circuitbreaker.CallNotPermittedException
```

Тонкость: `HttpURLConnection` на ответ 401 к POST с телом бросает `HttpRetryException`. Feign в этом случае
отдаёт `FeignException` со статусом −1, как при обрыве. Без проверки `statusOf` (`HotelErrorMapper.java:66-71`)
ошибка конфигурации токена ретраилась бы как недоступность Hotel.

### Числа устойчивости

`booking-service/src/main/resources/application.yml:43-75`:

- тайм-ауты Feign: `connect-timeout: 1000`, `read-timeout: 2000` (`:43-45`);
- Retry: `max-attempts: 3`, `wait-duration: 200ms`, экспоненциальный множитель 2, то есть паузы 200 и 400 мс (`:51-54`);
- CircuitBreaker `hotel`: окно из 10 вызовов, `minimum-number-of-calls: 5` (по умолчанию 100, тогда breaker
  в тестах не открылся бы), порог 50 %, 10 с в OPEN (`:69-73`);
- `hotelRelease` — те же ретраи, но без breaker (`:64-65`, `HotelClientAdapterImpl.java:46`). Компенсация
  должна проходить, даже когда breaker основного вызова открыт.

Ревьюер измерил на стенде: попытки шли с интервалами +202 и +410 мс, тайм-аут срабатывал через ~2 с,
третий вызов при OPEN завершился за 28 мс.

### Сервисный токен

`booking/security/ServiceTokenProvider.java:42-48`:

```java
public synchronized String token() {
  Instant now = clock.instant();
  if (cached == null || !now.isBefore(cached.getExpiresAt().minus(REFRESH_BEFORE_EXPIRY))) {
    cached = issue(now);
  }
  return cached.getTokenValue();
}
```

`synchronized` нужен, потому что поле `cached` общее для всех потоков запросов. Без него два потока могли бы
выпускать токен одновременно (`session_work.md:107`: «Потоконебезопасных общих объектов… быть не должно»).
Время берётся из бина `Clock`, поэтому в тесте его можно подменить. Интерцептор подключён только к клиенту Hotel:
класс `HotelFeignConfig` намеренно без `@Configuration` (`HotelFeignConfig.java:8-12`).

### Трассировка

Каждый сервис получил `micrometer-tracing-bridge-brave`, `management.tracing.sampling.probability: 1.0`
и шаблон уровня лога (`booking-service/…/application.yml:94-98`):

```yaml
logging:
  include-application-name: false
  pattern:
    level: "%5p [${spring.application.name:},%X{traceId:-},%X{spanId:-}]"
    correlation: ""
```

`%X{traceId}` — значение из MDC, его кладёт Micrometer Tracing. Два «выключателя» убирают блоки, которые
Boot 3.5 добавляет сам; без них traceId печатался бы в строке дважды. В Booking ещё нужен
`io.github.openfeign:feign-micrometer` (`booking-service/pom.xml`). В Spring Cloud OpenFeign он optional,
и без него заголовок `traceparent` в Hotel не уходит. В Gateway (WebFlux) нужно
`spring.reactor.context-propagation: auto`: запрос там обслуживают разные потоки Reactor, и без этого
MDC остаётся пустым.

Результат на стенде (из отчёта ревью), один `traceId` в трёх сервисах:

```
DEBUG [gateway,6ae246e5ab9fe326b7bc5c407b26398a,6a129e9decbfb75b] … Mapping [Exchange: GET …/api/bookings/spike-recommend]
INFO  [booking-service,6ae246e5ab9fe326b7bc5c407b26398a,981f0ae14277df72] … HotelClientAdapterImpl : hotel recommend …
DEBUG [hotel-service,6ae246e5ab9fe326b7bc5c407b26398a,2b6ad150991581e6] … DispatcherServlet : GET "/api/rooms/recommend…"
```

traceId один, spanId у каждого сервиса свой: span — это участок работы одного сервиса внутри общей трассы.

### Что происходит при ошибке

- Hotel отвечает 500: три попытки, лог `retry hotel: attempt N failed…, next in 200/400 ms`, затем
  `ERROR retry hotel: gave up after 3 attempts`. Клиенту уходит 503 `HOTEL_UNAVAILABLE` в `ErrorDto`.
- Hotel молчит дольше 2 с: `Read timed out` на каждой попытке, итог тот же. В тесте весь вызов занимает
  6–8,5 с (`HotelClientAdapterWireMockTest.java:164-180`).
- Сбоев в окне 50 % и больше (минимум 5 вызовов): breaker переходит в OPEN, лог
  `circuit breaker hotel: State transition from CLOSED to OPEN`. Следующие вызовы падают сразу,
  Hotel не вызывается (`:198-216`). Через 10 с breaker сам переходит в HALF_OPEN и пропускает пробные вызовы.
- Hotel отвечает 409: одна попытка, breaker не считает это сбоем. Десять 409 подряд breaker не открывают (`:236-251`).

### Связь с курсом

- `module_06:141-143`: Circuit Breaker — шаблон против каскадных отказов, сейчас Spring Cloud Circuit Breaker
  с Resilience4J. Breaker «размыкает цепь» при превышении порога ошибок/таймаутов и пробует восстановиться.
  В коде это `wait-duration-in-open-state` и `automatic-transition-from-open-to-half-open-enabled`.
- `module_06:145, :214, :460`: OpenFeign — декларативный клиент: `spring-cloud-starter-openfeign` + `@EnableFeignClients`
  + `@FeignClient(name=...)`, адрес из сервис-дискавери, балансировка через Spring Cloud LoadBalancer. Ровно так
  устроены `FeignConfig` и `HotelClient`.
- `module_06:147`: Micrometer Tracing добавляет `traceId` и `spanId` в логи всех сервисов (раньше это делал Sleuth).
- `module_06:157`: Spring Cloud сам не решает распределённые транзакции, нужна сага с компенсациями. Отсюда
  отдельный instance `hotelRelease` для компенсации.
- `module_01:3412+`: AOP и прокси. `@Retry`/`@CircuitBreaker` — аспекты, без `spring-boot-starter-aop` они молча
  не работают (комментарий в `booking-service/pom.xml`). Аспект срабатывает только при вызове через прокси,
  то есть из другого бина.

## Решения агента

| Решение | Альтернативы | Почему так |
|---|---|---|
| Устойчивость через аннотации Resilience4J на адаптере | Feign `Retryer`; Spring Retry; ручной цикл | ADR-005; `Retryer` Feign оставлен `NEVER_RETRY`, иначе повторы перемножились бы (3 × 3) |
| Retry снаружи CircuitBreaker | breaker снаружи | каждая попытка учитывается breaker-ом, а «OPEN» не повторяется бессмысленно |
| Отдельный instance `hotelRelease` без breaker | общий `hotel` | компенсация не должна блокироваться открытым breaker (критерий приёмки 8) |
| 409/4xx в `ignore-exceptions` у Retry и breaker | ретраить всё | 409 — ответ «номер занят», а не сбой; повтор его не изменит, а breaker не должен открываться от занятых номеров |
| `minimum-number-of-calls: 5` | дефолт 100 | при 100 breaker на учебной нагрузке не открылся бы никогда |
| Устойчивость проверена WireMock-тестами в Booking, а не spike-эндпойнтами Hotel с `?delayMs=`/`?fail=` | заглушка в Hotel | ред. 28.10: код Hotel параллельно меняет T-020; WireMock даёт точные задержки и коды без второго сервиса |
| `@EnableFeignClients` в отдельном `FeignConfig` | на `BookingServiceApplication` | `@WebMvcTest`-срезы не сканируют `@Configuration`, поэтому не поднимают Feign |
| Интерцептор в классе без `@Configuration` | глобальный бин | токен уходит только в Hotel, а не во все будущие Feign-клиенты |
| WireMock 3.13.2 | 4.x | 4.x на 2026-10-28 существует только в beta (коммит `58885a6`) |
| Обход `HttpRetryException` для 401 | клиент HttpClient 5 (`feign-hc5`) | новая зависимость; обход короче, и тест подтверждает, что 401 не ретраится |

## Что поймал ревью

Ревью: облачная сессия, opus `--effort high`, ветка `review/feign-resilience` @ `e8b740f`. Итог: в самой ветке
блокеров нет, но три поломки возникают при слиянии волны.

| Finding | Как исправлено |
|---|---|
| F1 — T-005 и T-012 обе добавили top-level `management:`/`logging:` в `gateway/…/application.yml`. Git слил без конфликта, и в файле оказалось два одинаковых ключа: `DuplicateKeyException`, Gateway не стартует | закрыто в merge-коммите `8459624`: оставлен один блок из T-005 |
| F2 — тест T-013 «одинаковые 401» сравнивает `traceId`, после подключения трассировки у каждого ответа он свой | закрыто в `feat/wave2` коммитом `7e634c4` (`body.remove("traceId")`) |
| F3 — modify/delete `SpikeController` в Booking (T-013 удалил, T-005 расширил) | закрыто в `8459624`: оставлен только `spike-recommend` до T-021 |
| F4 — USER-токен получал 200 на заглушке `release` в Hotel; критерий 5 не закрыть в этой ветке | перенесено и закрыто в T-020 (заглушка удалена, `@PreAuthorize SERVICE`) |
| F5 — нет теста «нет инстанса» через LoadBalancer | открыто, отложено в тест-тикет |
| F6 — нет автотеста, что `traceparent` уходит в Hotel | открыто, отложено в тест-тикет |
| F7 — в логе 401 печатается `status -1` (`HotelErrorMapper.java:82`) | открыто, T-090 |
| F8 — 400 `VALIDATION_FAILED` от Hotel теряет `fieldErrors` | открыто, отложено в T-021 (`/recommendations`) |
| F9 — `/actuator/circuitbreakers` и `/retries` открыты любому USER | по логу — «правка в integ», но в `feat/wave2` `exposure.include` ещё прежний: **не закрыто** |
| F10 — DRY: выпуск JWT скопирован из `JwtService` | открыто, T-090 |
| F11 — DEBUG `DispatcherServlet`/`RoutePredicateHandlerMapping` во всех профилях | по логу — «правка в integ», в `feat/wave2` ещё DEBUG: **не закрыто** |
| F12 — два теста нарушают AAA, spike-тесты лежат в тестах адаптера | открыто, T-090 |
| F13 — у spike-эндпойнта нет `@Operation` | косметика, spike удаляется |
| F14 — тикет просит трассировку «во всех модулях», а Eureka не трогать | решение записать в ADR-008 |
| F15 — два параметра CB (`automatic-transition…`, `register-health-indicator`) не описаны в ADR-005 | дописать в ADR |

## Оркестрация в этом тикете

- **Облачная сессия, ветка от общей базы.** Четыре тикета волны 2 (T-005, T-012, T-013, T-020) запущены
  одновременно в четырёх облачных сессиях. Все ветки начинаются от `feat/wave1` @ `a638a81`, промпты собраны
  скриптом `scripts/build-cloud-prompt.py`. Параллельность окупилась: четыре тикета сделаны за одну ночь.
- **Редакция тикета до старта («Ред. 28.10»).** Оркестратор заранее убрал пересечение зон. Код Hotel трогает
  только T-020, поэтому spike-эндпойнт Hotel с `delayMs/fail/conflict` заменён WireMock-тестами внутри Booking.
  Без этой правки две ветки правили бы один контроллер.
- **Заморозка контракта.** Маппинг ответов, ключ попытки и DTO взяты из `api-booking.md` §«Ручной выбор»
  и `api-hotel.md`. Поэтому DTO Booking совпали с DTO Hotel (T-020) поле в поле, хотя ветки писались
  независимо. Это подтвердило ревью T-020.
- **Независимое ревью облаком** с effort `high` (в логе: «проверка, дошёл ли effort»). Ревьюер не верил
  отчёту: поставил JDK 17, прогнал `mvn verify`, поднял четыре jar, измерил интервалы ретраев и traceId в логах.
- **Пробное слияние волны.** Ревьюер сливал ветку с соседями через `git merge --no-commit --no-ff` и потом
  `--abort`. Так нашлись F1–F3, которых нет ни в одной ветке по отдельности. F1 особенно коварен: git сообщил
  об «успешном» слиянии, а YAML стал невалидным.
- **Гейт Spotless** (`mvn -q spotless:check` → 0) входит в обычный прогон ревью.
- **Squash в `main`** ещё не сделан: волна копится в `feat/wave2`.
- **Что было бы лучше.** F1 предсказуем: и T-005, и T-012 по тексту тикетов добавляли трассировку в Gateway.
  Надёжнее было бы отдать Gateway целиком одному тикету (T-012), а T-005 ограничить Booking и Hotel.
  F9 и F11 помечены как «правка в integ», но в `feat/wave2` не сделаны. Решение «правим при слиянии» стоит
  сразу превращать в строку чек-листа слияния.

## Проверь себя

1. Почему `@Retry` стоит «снаружи» `@CircuitBreaker` и что изменилось бы при обратном порядке?
2. Что будет, если убрать из `pom.xml` `spring-boot-starter-aop`, а аннотации оставить?
3. Hotel ответил 409 десять раз подряд. Сколько HTTP-запросов ушло в Hotel и в каком состоянии breaker? А если это были 500?
4. Зачем `release` вынесен в отдельный instance `hotelRelease` без CircuitBreaker?
5. (в стиле итогового теста) Какой шаблон отказоустойчивости при превышении порога ошибок перестаёт вызывать
   удалённый сервис и сразу возвращает ошибку или fallback?
   - а) Service Discovery
   - б) Circuit Breaker
   - в) API Gateway
   - г) Config Server

<details><summary>Ответы</summary>

1. Retry снаружи: каждая попытка — отдельный вызов, который breaker учитывает в окне, а
   `CallNotPermittedException` при OPEN Retry не повторяет (`ignore-exceptions`). При обратном порядке breaker
   видел бы три попытки как один вызов и открывался бы медленнее, а Retry внутри продолжал бы долбить Hotel.
2. Аннотации молча перестанут работать: ни повторов, ни breaker. Это аспекты AOP, без AspectJ прокси не
   создаётся. Тесты ретраев упадут, а прод даже не выдаст ошибку.
3. При 409: 10 запросов, по одному на вызов, breaker CLOSED, `failedCalls = 0` (тест
   `confirm_tenConflicts_breakerStaysClosed`). При 500: первый вызов делает 3 попытки, второй — ещё 2. На 5-й
   попытке окно достигает `minimumNumberOfCalls = 5` при 100 % сбоев, breaker переходит в OPEN, и дальше
   вызовы падают без запросов (`confirm_repeatedFailures…`).
4. Компенсация нужна именно тогда, когда с Hotel что-то не так. Если бы она шла через тот же breaker, при
   OPEN снять блокировку было бы нельзя и слот «застрял» бы.
5. б) Circuit Breaker (`module_06:141-143`).
</details>
