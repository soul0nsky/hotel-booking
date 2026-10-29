# ADR-005. Вызовы Booking → Hotel: OpenFeign + Resilience4J (Timeout, Retry, CircuitBreaker)

**Статус:** принято, детали подтверждены спайком · **Критерий:** 2

## Контекст
ТЗ: тайм-аут и ограниченное число повторов с увеличивающимся интервалом, при исчерпании —
компенсация; последовательность локальных транзакций, без глобальных.
Рубрика 2 на 5 баллов — «Retry/Timeout/CircuitBreaker на взаимодействии с Hotel».
Курс, модуль 6: OpenFeign, Circuit Breaker с Resilience4J по умолчанию.

## Решение
- Клиент: `spring-cloud-starter-openfeign`, `@FeignClient(name = "hotel-service")` — адрес из
  Eureka, балансировка Spring Cloud LoadBalancer.
- Тайм-ауты Feign: `spring.cloud.openfeign.client.config.hotel-service.connect-timeout=1000`,
  `read-timeout=2000` (мс). Собственный `Retryer` Feign не используется (по умолчанию
  `Retryer.NEVER_RETRY`) (проверено по коду OpenFeign 4.3.3).
- Устойчивость: `spring-cloud-starter-circuitbreaker-resilience4j` **+ `spring-boot-starter-aop`**
  (без AspectJ аннотации молча игнорируются) + аннотации Resilience4J
  `@Retry` и `@CircuitBreaker` на методах адаптера `HotelClientAdapter` (обёртка над Feign-клиентом).
  - Адаптер переводит ответы Hotel в доменные исключения: 409 → `RoomConflictException`,
    прочие 4xx → `HotelClientException`; 5xx, 503 `ROOM_BUSY`, тайм-аут, ошибка соединения →
    `HotelUnavailableException`.
  - Retry (instance `hotel`): `maxAttempts=3`, `waitDuration=200ms`, экспоненциальный backoff ×2;
    `retryExceptions` — только `HotelUnavailableException`: 409, прочие 4xx и открытый breaker
    (`CallNotPermittedException`) не ретраятся.
  - CircuitBreaker (instance `hotel`): `slidingWindowSize=10`, `minimumNumberOfCalls=5`
    (по умолчанию 100 — breaker не открылся бы), `failureRateThreshold=50`,
    `waitDurationInOpenState=10s`; `ignoreExceptions` — `RoomConflictException`,
    `HotelClientException` (бизнес-отказ «номер занят» — не сбой Hotel);
    `automaticTransitionFromOpenToHalfOpenEnabled=true` (через 10 с OPEN сам переходит в
    HALF_OPEN, не дожидаясь следующего вызова), `permittedNumberOfCallsInHalfOpenState=3` (по
    умолчанию 10: при редких запросах breaker надолго застрял бы в HALF_OPEN; три успешных пробы
    закрывают его, сбой проб открывает снова), `registerHealthIndicator=true` (индикатор breaker
    зарегистрирован, но OPEN не переводит `/actuator/health` в DOWN: Hotel лежит, а Booking жив —
    проверено на стенде).
  - Порядок: Retry снаружи CircuitBreaker — `RetryAspect` order `LOWEST_PRECEDENCE-5`,
    `CircuitBreakerAspect` `LOWEST_PRECEDENCE-4` (проверено по коду Resilience4J 2.2.0).
  - **`release` — отдельный instance `hotelRelease`: только Retry, без CircuitBreaker.**
    Компенсация нужнее всего именно когда Hotel сбоит и breaker открыт; не дошедший release
    добирает reaper (ADR-004).
- Сага: оркестратор `BookingSaga` (сам транзакций не открывает), шаги в БД — отдельный бин
  `BookingSteps` (каждый метод — своя `@Transactional`), компенсация — `ReservationReleaser`;
  точка входа — `BookingServiceImpl.create`. Три шага, каждый в своей локальной транзакции:
  1. `BookingSteps.createPending` — PENDING → коммит;
  2. вне транзакции `HotelClientAdapter.confirm` (Retry+CB+Timeout);
  3. `BookingSteps.confirm` → CONFIRMED; при исключении/исчерпании `BookingSteps.cancelPending` →
     CANCELLED и `ReservationReleaser.release` (instance `hotelRelease`; если не прошёл — WARN с
     `bookingId`, `hotel_released=false`, добирает reaper `BookingReaper`).
     После 409 release тоже вызывается — блокировки не было, но вызов идемпотентен и безвреден.
- Ключевые шаги логируются с `bookingId`/`requestId` в MDC (ADR-008).

## Последствия
- Повторы безопасны благодаря `requestId` (ADR-004).
- Тестируется WireMock-ом: 500 → ретраи → CANCELLED; задержка > read-timeout → CANCELLED;
  повтор `requestId` → одна бронь.

## Отклонено
- `RestClient`/`WebClient` вручную — больше кода, курс показывает Feign.
- Глобальная транзакция (XA/2PC) — запрещена ТЗ.
- Брокер сообщений (асинхронная сага) — не требуется, +инфраструктура.
