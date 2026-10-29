# ADR-008. Трассировка и логирование: Micrometer Tracing, traceId + bookingId

**Статус:** принято, детали подтверждены спайком · **Критерии:** 5, 12, 13

## Контекст
ТЗ: ключевые шаги логируются с единым `bookingId` (:105), в логах видны переходы состояний и
результат компенсации (:108). Рубрика 13: структурные логи + корреляция по `traceId` (:300);
рубрика 5: «трассировка запросов» на Gateway (:236). Курс: Micrometer Tracing (W3C Trace
Context) вместо Sleuth, визуализация — Zipkin/Jaeger (module_06:83, :147, :445).

## Решение
- Во всех модулях, кроме `eureka-server`: `spring-boot-starter-actuator` +
  `micrometer-tracing-bridge-brave`; `management.tracing.sampling.probability=1.0`.
- `eureka-server` без трассировки: через него не идут бизнес-запросы (только регистрация и
  обновление реестра).
- Распространение контекста: Gateway → сервисы (заголовок W3C `traceparent`), Booking → Hotel
  через Feign.
  - Feign: нужна зависимость **`io.github.openfeign:feign-micrometer`** (версия из BOM) — в
    `spring-cloud-openfeign-core` 4.3.3 она `optional`; свойство
    `spring.cloud.openfeign.micrometer.enabled` по умолчанию `true`, но конфигурация включается
    только при наличии класса `MicrometerObservationCapability` (проверено по коду).
  - Gateway (реактивный): **обязательно** `spring.reactor.context-propagation=auto`
    (+ `io.micrometer:context-propagation`, если не придёт транзитивно) — без него MDC в
    реактивных цепочках пуст. В аналогичных учебных проектах это потребовало отдельной правки
    («enable reactor context propagation for gateway tracing»). Проверяется по результату:
    traceId в строках лога Gateway.
- `traceId` должен быть и на GET-запросах (в аналогичных проектах он бывал пустым на GET):
  проверяется по логам.
- Доказательство для проверяющего: сценарий «Трассировка» в [`docs/scenarios.md`](../scenarios.md)
  (тот же traceId в заголовке ответа и в логах трёх сервисов); скриншот Zipkin с трассой
  «Gateway → Booking → Hotel» — при подключении Zipkin.
- Шаблон лога (`logging.pattern.level`) в gateway и hotel-service:
  `%5p [${spring.application.name:},%X{traceId:-},%X{spanId:-}]`; в booking-service — четвёртым
  полем `bookingId`: `%5p [${spring.application.name:},%X{traceId:-},%X{spanId:-},%X{bookingId:-}]`.
- `bookingId` и `requestId` (клиентский UUID) — в MDC на всё время саги и шагов reaper
  (`BookingMdc`, очистка в `finally`). В строку лога попадает только `bookingId` — четвёртое поле
  шаблона Booking, вне саги пустое; `requestId` в шаблоне нет, ключ попытки
  `<bookingId>:<roomId>` виден в тексте строк вызова Hotel. Пример:
  `INFO [booking-service,6ae25a44…,c205578e…,104] … booking 104 PENDING -> CONFIRMED`.
- `traceId` возвращается клиенту в `ErrorDto.traceId` и заголовком ответа `X-Trace-Id`
  (на Gateway — `WebFilter` `TraceIdWebFilter` с порядком раньше Security, поэтому заголовок
  есть и на 401, и на 404 без маршрута).
- Zipkin — опционально, в поставку не входит (нужна зависимость `zipkin-reporter-brave` и свой
  сервер Zipkin); без него всё работает, трассы коррелируются по `traceId` в логах.

## Отклонено
- Spring Cloud Sleuth — устарел, не поддерживает Boot 3 (module_06:147).
- JSON-логи (logstash-encoder) — отложено: «структурные» в рубрике закрываются единым шаблоном
  с ключевыми полями.
