# Сага бронирования

Бронь затрагивает две базы: Booking хранит саму бронь, Hotel — блокировку номера на даты
(`room_reservations`). Глобальной транзакции нет (ТЗ запрещает XA/2PC): бронь проходит
последовательность локальных транзакций с компенсацией при сбое. Решения —
[ADR-004](adr/ADR-004-reservations-saga.md) и [ADR-005](adr/ADR-005-feign-resilience4j.md).

## Шаги

1. **Booking, транзакция 1:** проверить ключ идемпотентности; создать бронь `PENDING` и
   закоммитить её **до** вызова Hotel — бронь видна в базе, даже если процесс упадёт дальше.
2. **Booking → Hotel, вне транзакции:** `POST /api/rooms/{roomId}/confirm-availability`
   с телом `{bookingId, requestId: "<bookingId>:<roomId>", startDate, endDate}` и сервисным
   JWT (роль SERVICE). Hotel в одной своей транзакции блокирует строку номера и ставит
   ACTIVE-резервацию.
3. **Booking, транзакция 2:** `PENDING → CONFIRMED` (успех) или `PENDING → CANCELLED` + компенсация
   `POST /api/rooms/{roomId}/release` (ошибка). Переход условный: выполняется, только если бронь
   всё ещё `PENDING`.

Каждый переход пишется в лог INFO (`booking {} PENDING created room={} dates={}..{}` — при
автоподборе `room=auto`, `booking {} PENDING -> CONFIRMED`, `booking {} PENDING -> CANCELLED
reason={}`), ретраи и неуспешный release — WARN, исчерпание ретраев — ERROR. `bookingId` и
`requestId` лежат в MDC всё время саги; `bookingId` выводится четвёртым полем шаблона лога Booking,
`traceId` — в каждой строке лога всех трёх сервисов ([ADR-008](adr/ADR-008-tracing-logging.md)):

```
INFO [booking-service,6ae25a44830a90f62a6b5570f6a33a39,c205578ee4772cec,104] … BookingSaga : booking 104 PENDING created room=10 dates=2026-12-07..2026-12-09
INFO [booking-service,6ae25a44830a90f62a6b5570f6a33a39,c205578ee4772cec,104] … HotelClientAdapterImpl : hotel confirm-availability room=10 requestId=104:10
INFO [booking-service,6ae25a44830a90f62a6b5570f6a33a39,c205578ee4772cec,104] … BookingSaga : booking 104 PENDING -> CONFIRMED
```

## Код

| Класс (`booking-service`, `service.impl`) | Роль в саге |
|---|---|
| `BookingServiceImpl` | `create`: повтор `requestId` → 200 без саги, иначе PENDING и запуск саги; `cancel`: отмена пользователем |
| `BookingSteps` | шаги в БД, каждый метод — своя транзакция: `createPending`, `assignRoom`, условные `confirm`/`cancelPending`/`cancelStalePending` (только из PENDING) и `cancelConfirmed`, `markHotelReleased` |
| `BookingSaga` | оркестратор: confirm, автоподбор, решение по ответу Hotel; транзакций не открывает |
| `ReservationReleaser` | release и флаг `hotel_released` по общему правилу ниже |
| `BookingReaper` | фоновое восстановление раз в 30 с |
| `BookingMdc` | `bookingId`, `requestId` в MDC, очистка в `finally` |

Вызовы Hotel — `client.HotelClientAdapterImpl` (`@Retry`, `@CircuitBreaker`) поверх Feign-клиента
`HotelClient`; ответы Hotel в исключения переводит `HotelErrorMapper`.

## Диаграмма

```mermaid
sequenceDiagram
    autonumber
    actor C as Клиент
    participant G as Gateway :8080
    participant B as Booking :8082
    participant BDB as H2 booking
    participant H as Hotel :8081
    participant HDB as H2 hotel

    C->>G: POST /api/bookings {requestId, roomId, startDate, endDate} + JWT
    G->>G: проверка JWT, X-Trace-Id
    G->>B: проксирование (traceparent)
    B->>BDB: есть бронь (user_id, request_id)?
    alt повтор requestId
        BDB-->>B: бронь найдена
        B-->>C: 200 + бронь в текущем статусе (сага не запускается)
    else новый запрос
        B->>BDB: INSERT booking PENDING, COMMIT
        B->>H: confirm-availability {bookingId, requestId = "bookingId:roomId"} + сервисный JWT
        H->>HDB: SELECT room FOR UPDATE (LOCK_TIMEOUT 1 c)
        alt номер свободен
            H->>HDB: INSERT reservation ACTIVE, times_booked + 1, COMMIT
            H-->>B: 200 ReservationResponse
            B->>BDB: PENDING -> CONFIRMED (если всё ещё PENDING)
            B-->>C: 201 + Location, status CONFIRMED
        else пересечение дат / номер на ремонте
            H-->>B: 409 ROOM_ALREADY_BOOKED / ROOM_UNAVAILABLE
            B->>BDB: PENDING -> CANCELLED
            B->>H: release (идемпотентно, блокировки не было)
            H-->>B: 200 (надгробие RELEASED)
            B-->>C: 409 с кодом Hotel, "Booking N cancelled: ..."
        else Hotel недоступен, 5xx, 503 ROOM_BUSY, тайм-аут 2 c
            loop Retry: 3 попытки, пауза 200 мс, затем 400 мс
                B-xH: confirm-availability
            end
            Note over B: попытки исчерпаны или CircuitBreaker OPEN
            B->>BDB: PENDING -> CANCELLED, hotel_released = false
            B->>H: release (Retry без CircuitBreaker)
            alt release прошёл
                H-->>B: 200
                B->>BDB: hotel_released = true
            else release не прошёл
                Note over B: WARN bookingId, слот добирает reaper
            end
            B-->>C: 503 HOTEL_UNAVAILABLE
        end
    end

    Note over B,H: Reaper в Booking, раз в 30 с
    loop каждые 30 с
        B->>BDB: PENDING старше 1 мин, CANCELLED с hotel_released = false
        B->>BDB: PENDING -> CANCELLED (условно)
        B->>H: release "bookingId:roomId"
        H-->>B: 200 или 404 ROOM_NOT_FOUND
        B->>BDB: hotel_released = true
    end
```

## Исходы `POST /api/bookings` (ручной выбор номера)

Booking переводит ответ Hotel на confirm в доменное исключение в `HotelClientAdapter` и решает,
повторять ли вызов и считать ли его сбоем для CircuitBreaker:

| Ответ Hotel на confirm | Исключение | Retry | Сбой CB | Итог → ответ клиенту |
|---|---|---|---|---|
| 200 | — | — | нет | CONFIRMED → 201 |
| 409 (любой код) | `RoomConflictException` | нет | нет | CANCELLED → 409 с **кодом Hotel** (`ROOM_ALREADY_BOOKED`, `ROOM_UNAVAILABLE`, `RESERVATION_RELEASED`) |
| 404 `ROOM_NOT_FOUND` | `HotelClientException` | нет | нет | CANCELLED → 404 `ROOM_NOT_FOUND` |
| прочие 4xx (400, 401, 403) | `HotelClientException` | нет | нет | CANCELLED → 500 `INTERNAL_ERROR` (ошибка конфигурации, лог ERROR) |
| 5xx, 503 `ROOM_BUSY`, тайм-аут, нет соединения, нет инстанса | `HotelUnavailableException` | да, 3 попытки, 200 мс ×2 | да | исчерпано → CANCELLED + release → 503 `HOTEL_UNAVAILABLE` |
| breaker OPEN | `CallNotPermittedException` | нет | — | CANCELLED + release → 503 `HOTEL_UNAVAILABLE` |

При итоге CANCELLED бронь остаётся в истории, `message` ошибки содержит её id:
`Booking 42 cancelled: <причина>`. Если пользователь из токена удалён — 401 `UNAUTHORIZED` до
начала саги.

## Автоподбор (`autoSelect: true`)

1. Booking запрашивает у Hotel `GET /api/rooms/recommend?startDate&endDate[&hotelId]` (Retry +
   CircuitBreaker, сервисный токен). Сбой → CANCELLED (`room_id = NULL`) → 503 `HOTEL_UNAVAILABLE`;
   пустой список → CANCELLED → 409 `NO_ROOMS_AVAILABLE`.
2. Берутся до 3 первых номеров в порядке рекомендаций (`times_booked ASC, id ASC` — так нагрузка
   распределяется равномерно, [ADR-007](adr/ADR-007-times-booked.md)). Перед каждой попыткой
   `bookings.room_id` = текущий номер (локальная транзакция), затем confirm с ключом
   `"<bookingId>:<roomId>"`:
   - 200 → CONFIRMED → 201;
   - 409 или 404 → блокировки не возникло, переход к следующему номеру;
   - сбой Hotel или breaker OPEN → **перебор прекращается**: release этой попытки, CANCELLED →
     503 `HOTEL_UNAVAILABLE`. Если release не прошёл, `room_id` остаётся этим номером
     (`hotel_released = false`) — reaper знает, что снимать. У брони никогда нет больше одной
     возможной ACTIVE-резервации.
3. Все попытки дали 409/404 → CANCELLED → 409 `NO_ROOMS_AVAILABLE`.

## Идемпотентность

Два независимых ключа:

| Ключ | Кто задаёт | Где хранится | Что защищает |
|---|---|---|---|
| `requestId` клиента (UUID) | клиент в теле `POST /api/bookings` | `bookings.request_id`, `UNIQUE(user_id, request_id)` | повтор запроса клиента (сетевой сбой, двойной клик) → та же бронь, **200**, новая сага не запускается; тело повтора не сравнивается |
| ключ попытки `"<bookingId>:<roomId>"` | Booking из **своего** id брони | `room_reservations.request_id`, `UNIQUE` | повтор confirm/release (ретраи Resilience4J, reaper) → та же резервация, `times_booked` меняется один раз |

Гонка двух одинаковых запросов клиента: второй получает нарушение UNIQUE, ловит его снаружи
транзакции и перечитывает бронь в новой транзакции → 200. В Hotel так же: нарушение UNIQUE
ключа попытки → перечитать и ответить как на повтор.

Ключ попытки строится из id брони в базе Booking, а не из клиентского `requestId`: клиент не
может подобрать чужой ключ и снять чужую резервацию. Вторая линия защиты — Hotel сверяет
`booking_id` найденной резервации с `bookingId` запроса; не совпал → 409, ничего не меняется.

Release идемпотентен и безопасен в любом порядке с confirm:

| Состояние резервации с этим ключом | `release` | поздний `confirm` |
|---|---|---|
| ACTIVE | → RELEASED, `times_booked − 1` (не ниже 0), 200 | — |
| RELEASED | 200 без изменений | 409 `RESERVATION_RELEASED` |
| нет | вставить «надгробие» RELEASED без дат, 200 | 409 `RESERVATION_RELEASED` |

Поэтому компенсация после тайм-аута корректна, даже если confirm дошёл до Hotel позже release.

## Блокировки в Hotel ([ADR-004](adr/ADR-004-reservations-saga.md))

- `confirm-availability` и `release` выполняются в одной транзакции под пессимистической
  блокировкой строки номера (`RoomRepository.findLockedById`, `@Lock(PESSIMISTIC_WRITE)`,
  `SELECT … FOR UPDATE`). Все вызовы по одному номеру выстраиваются в очередь, поэтому из N
  параллельных броней на пересекающиеся даты ровно одна получает ACTIVE, остальные — 409.
- Порядок проверок под блокировкой: ключ попытки (повтор/чужой ключ/RELEASED) → `available` →
  пересечение с ACTIVE (`existing.start < new.end AND existing.end > new.start`) → вставка и
  `times_booked + 1`.
- Ожидание блокировки ограничено: `LOCK_TIMEOUT=1000` в URL H2 — меньше read-timeout Booking
  (2000 мс). Не дождались → 503 `ROOM_BUSY` + `Retry-After: 1`, и Booking повторяет вызов как
  временный сбой, а не ловит собственный тайм-аут.
- Удаление номера или отеля берёт те же блокировки (номера отеля — по возрастанию id, без
  взаимных блокировок): параллельный confirm не вставит резервацию, которую удалит каскад.
- Блокировка живёт в БД, а не в JVM — корректно и при нескольких инстансах Hotel с общей базой.

## Retry, Timeout, CircuitBreaker ([ADR-005](adr/ADR-005-feign-resilience4j.md))

Настройки — `booking-service/src/main/resources/application.yml`:

| Механизм | Где | Значение |
|---|---|---|
| Тайм-ауты Feign | `spring.cloud.openfeign.client.config.hotel-service` | `connect-timeout: 1000`, `read-timeout: 2000` (мс); свой `Retryer` Feign не используется |
| Retry `hotel` | `resilience4j.retry.instances.hotel` | `max-attempts: 3`, `wait-duration: 200ms`, экспоненциально ×2 (200 → 400 мс); повторяется только `HotelUnavailableException` |
| CircuitBreaker `hotel` | `resilience4j.circuitbreaker.instances.hotel` | окно 10 вызовов, минимум 5, порог 50 % сбоев, OPEN 10 с, затем HALF_OPEN с 3 пробными вызовами; бизнес-отказы (`RoomConflictException`, `HotelClientException`) сбоем не считаются |
| Retry `hotelRelease` | `resilience4j.retry.instances.hotelRelease` | те же ретраи, **без** CircuitBreaker: компенсация нужнее всего, когда Hotel сбоит и breaker открыт |

- Retry стоит снаружи CircuitBreaker: каждая попытка учитывается breaker-ом, а
  `CallNotPermittedException` (OPEN) не повторяется.
- confirm и recommend — instance `hotel` (Retry + CircuitBreaker), release — `hotelRelease`.
- Каждый ретрай и смена состояния breaker пишутся в лог WARN, исчерпание попыток — ERROR
  (`ResilienceLoggingConfig`).
- Состояние — только ADMIN (USER — 403):
  `curl -s localhost:8082/actuator/circuitbreakers -H "Authorization: Bearer $ADMIN_TOKEN"` и
  `/actuator/retries`. OPEN не переводит `/actuator/health` Booking в DOWN.
- Hotel остановлен, ручной выбор номера: первый запрос клиента — 3 попытки confirm и 3 попытки
  release (по 200 и 400 мс между ними), ответ 503 примерно через 1,2–1,3 с. Каждый запрос клиента
  даёт breaker до 3 сбоев, а `minimumNumberOfCalls=5`, поэтому breaker открывается уже на **втором**
  запросе (на его 2-м сбое при 50 % от 10 вызовов окна, если до этого были успехи, или на 5-м
  вызове при пустом окне). Дальше confirm не вызывается, 503 приходит примерно через 0,6 с —
  остаются только ретраи release (у него breaker нет); через 10 с — HALF_OPEN.

## Отмена `DELETE /api/bookings/{id}`

| Состояние брони | Ответ |
|---|---|
| чужая (для USER) или не существует | 404 `BOOKING_NOT_FOUND` |
| PENDING | 409 `BOOKING_IN_PROGRESS` — сага ещё идёт |
| CANCELLED | 200 без изменений |
| CONFIRMED, `startDate <= сегодня` | 409 `BOOKING_ALREADY_STARTED` — прошлое остаётся историей загрузки |
| CONFIRMED в будущем | CANCELLED (`hotel_released = false`, коммит) → release → 200; неуспех release ответ не меняет, добирает reaper |

ADMIN видит и отменяет любую бронь.

## Reaper

Фоновая задача Booking (`@Scheduled`, раз в 30 с) восстанавливает согласованность после сбоев:

- PENDING, `updated_at` старше 1 минуты (процесс упал посреди саги) → условный переход в CANCELLED
  + release текущей попытки;
- CANCELLED с `hotel_released = false` (release не прошёл) → повторить release.

Release по общему правилу: `room_id IS NULL` → `hotel_released = true` без вызова; ответ 200 или
404 `ROOM_NOT_FOUND` (номер удалён — блокировки нет) → `hotel_released = true`; 409 (под ключом
попытки резервация другой брони — нашей нет, повтор дал бы тот же ответ) → `hotel_released = true` и
ERROR в лог; иначе WARN и следующая попытка через 30 с. Каждое действие логируется с `bookingId`: `booking {} CANCELLED with
unreleased room={}, reaper retries release`, затем `booking {} released room={}` или
`booking {} release of room={} failed, reaper will retry: …`; зависший PENDING —
`booking {} PENDING -> CANCELLED reason=stuck since … (reaper)`. В тестах reaper
отключается свойством `booking.reaper.enabled=false`.

Условные переходы (`PENDING → …` только если бронь всё ещё PENDING) разрешают гонку саги и
reaper: если reaper успел отменить бронь, а confirm прошёл, сага снимает блокировку release и
отвечает 503 `HOTEL_UNAVAILABLE`.
