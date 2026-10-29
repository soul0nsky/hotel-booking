# ADR-004. Занятость по датам ведёт Hotel; идемпотентность, конкурентность, восстановление

**Статус:** принято (2026-10-28) · **Критерии:** 1, 2, 3, 8

## Контекст
- `confirm-availability` — «временная блокировка слота на указанный период» (:137), `release`
  снимает её (:138). Значит, Hotel хранит блокировки **с датами**.
- «Занятость определяется по таблице BOOKINGS» (:154), но она в другой БД (Booking). Hotel не
  может читать её в транзакции → проверка пересечения дат локальна для Hotel.
- `rooms.available` — операционная доступность (ремонт), **не** занятость (:154).
- Повтор запроса не создаёт дубликат и не меняет доступность повторно (:104).
- Конкурентные брони одного номера на пересекающиеся даты → 409 без дубликатов (:107).
- Ошибка или тайм-аут → CANCELLED + снятие блокировки, «если она была установлена» (:98).
  При тайм-ауте Booking **не знает**, успел ли Hotel → компенсация обязана быть безопасной
  в обоих случаях, в том числе если confirm дойдёт до Hotel **позже** release.

## Решение — Hotel

### Таблица `room_reservations`
`id, room_id (FK rooms), booking_id, request_id (UNIQUE), start_date, end_date (NULL у
«надгробия»), status (ACTIVE | RELEASED), created_at, released_at`;
индекс `(room_id, status, start_date, end_date)`.

Ключ одной попытки — `request_id` (на каждую попытку бронирования конкретного номера свой,
см. Booking ниже). Интервал полуоткрытый `[start_date, end_date)`: день выезда свободен.
Пересечение: `existing.start < new.end AND existing.end > new.start`.

### `POST /api/rooms/{id}/confirm-availability {bookingId, requestId, startDate, endDate}`
Одна транзакция:
1. `SELECT room ... FOR UPDATE` (`@Lock(PESSIMISTIC_WRITE)`) — сериализует **все** вызовы по
   номеру, включая повторы того же `requestId`;
2. **под блокировкой** искать резервацию по `request_id`:
   - ACTIVE → вернуть 200 с ней (повтор успешного вызова, ничего не менять);
   - RELEASED → 409 `RESERVATION_RELEASED` (компенсация уже прошла — поздний confirm не воскрешает слот);
3. `room.available = false` → 409 `ROOM_UNAVAILABLE`;
4. есть ACTIVE-пересечение → 409 `ROOM_ALREADY_BOOKED`;
5. вставить ACTIVE, `times_booked += 1` (ADR-007) → 200.

Одинаковые `requestId` к **разным** номерам невозможны (requestId включает roomId). Нарушение
UNIQUE как последняя страховка → перечитать по `request_id` и ответить по п. 2.

### `POST /api/rooms/{id}/release {bookingId, requestId}`
Одна транзакция, та же блокировка номера:
- найдена ACTIVE по `request_id` → RELEASED, `released_at`, `times_booked -= 1` (не ниже 0) → 200;
- найдена RELEASED → 200 без изменений (идемпотентно);
- **не найдена** → вставить «надгробие» RELEASED с этим `request_id` (даты NULL) → 200.
  Если confirm придёт позже, он увидит RELEASED и вернёт 409 (п. 2).

### Блокировки H2 под нагрузкой
- URL: `jdbc:h2:mem:hotel;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=1000` — меньше read-timeout Booking (2000 мс),
  иначе Booking уходит в тайм-аут раньше, чем Hotel отдаёт 503.
- Не дождался блокировки (`PessimisticLockingFailureException`, `CannotAcquireLockException`)
  → **503** `ROOM_BUSY` (+`Retry-After: 1`): Booking ретраит его как временную ошибку (ADR-005).

### Поиск свободных номеров
`GET /api/rooms` и `/recommend` принимают `startDate`, `endDate` (для `/recommend` обязательны;
для `/api/rooms` необязательны — без дат возвращаются `available = true`). Свободен = `available
= true` и нет ACTIVE-пересечения. Отклонение от ТЗ :135–136 (там дат нет) описано в README.

## Решение — Booking

### Идемпотентность запроса клиента
- `requestId` (UUID) в теле `POST /api/bookings`, обязателен. Ограничение
  `UNIQUE(user_id, request_id)`.
- Повтор того же пользователя с тем же `requestId` → 200 с существующей бронью в её текущем
  статусе (PENDING / CONFIRMED / CANCELLED), новая сага не запускается.
- Гонка двух одинаковых запросов → второй ловит нарушение UNIQUE → перечитывает и отвечает как повтор.

### Валидация
`startDate >= сегодня`, `endDate > startDate` — Bean Validation на DTO (400) + CHECK в БД.

### Сага (шаги и устойчивость — ADR-005)
1. Локальная транзакция: бронь PENDING (+`room_id` выбранного номера) → коммит.
2. `confirm-availability` с `requestId` попытки = `<bookingId>:<roomId>` (ред. 28.10: ключ из
   клиентского requestId позволял подобрать чужой и снять чужую резервацию; Hotel дополнительно
   сверяет `booking_id`).
3. Успех → CONFIRMED. Ошибка/тайм-аут/исчерпание ретраев → CANCELLED и `release` той же попытки.
   После **409** release не нужен (блокировки не было) — вызывается всё равно: идемпотентно и безвредно.

### Ручной выбор номера (`autoSelect = false`)
409 от Hotel не ретраится: CANCELLED, клиенту 409.

### Автоподбор (`autoSelect = true`)
- Номера из `/recommend`, по порядку, не более 3 попыток.
- 409 или 404 по номеру → блокировки не возникло, следующий номер (не отмена брони).
- Сбой Hotel или тайм-аут по номеру (`HotelUnavailableException`, открытый breaker) → исход
  попытки неизвестен: **release этой попытки, перебор прекращается**, бронь CANCELLED, клиенту
  503 `HOTEL_UNAVAILABLE`. К следующему номеру переходят только после 409/404. Так у брони в
  любой момент не больше одной возможной ACTIVE-резервации; если release не прошёл, `room_id`
  остаётся этим номером, и его добирает reaper. Подробно — [`docs/saga.md`](../saga.md).
- Перед каждой попыткой `bookings.room_id` обновляется на текущий номер (локальная транзакция).
- Ни один номер не подошёл → CANCELLED, 409 `NO_ROOMS_AVAILABLE`.

### Отмена пользователем `DELETE /api/bookings/{id}`
- Чужая бронь → 404 (не раскрываем существование). ADMIN может отменить любую.
- CONFIRMED в будущем → локально CANCELLED с `hotel_released = false` → `release` (с ретраями) →
  `hotel_released = true`.
- CONFIRMED с `startDate <= сегодня` → 409 `BOOKING_ALREADY_STARTED` (прошлое — история загрузки, ADR-007).
- CANCELLED → 200 без изменений (идемпотентно).
- PENDING → 409 `BOOKING_IN_PROGRESS` (сага ещё идёт).

### Восстановление после сбоя (reaper)
Процесс Booking может упасть между шагами саги. Плановая задача (`@Scheduled`, раз в 30 с):
- PENDING старше 1 мин → CANCELLED + `release(room_id, requestId)` текущей попытки;
- CANCELLED с `hotel_released = false` → повторить `release`.
Все действия логируются с `bookingId` (ADR-008).

Колонки Booking сверх ТЗ: `request_id`, `hotel_released`, `updated_at`.

## Последствия
- Источник истины о занятости — Hotel; Booking хранит историю и статусы.
- Блокировка в БД, не в JVM: корректно и при нескольких инстансах Hotel с общей БД.
- Известное ограничение: если `release` предыдущей попытки автоподбора не прошёл и после
  ретраев, а процесс упал до reaper — слот останется ACTIVE. Логируется WARN; ручное снятие
  через `release` того же `requestId`. Описано в README.

## Отклонено
- `synchronized`/`ReentrantLock` в JVM — не переживает второй инстанс.
- `@Version` на Room — конкуренты получают исключение и должны ретраить; пессимистическая
  блокировка проще для доказательства «ровно одна бронь».
- Проверка пересечений в Booking — у Booking нет блокировок Hotel, гонка между сервисами.
- Проверка `request_id` до захвата блокировки — повтор во время первого вызова видел свою же
  резервацию как чужую и получал ложный 409.

## Проверено (тесты Hotel, `ReservationIntegrationTest`)
- [x] N потоков на один номер и пересекающиеся даты → ровно одна ACTIVE, остальные 409
- [x] повтор confirm тем же `requestId` во время первого вызова → 200, одна резервация
- [x] release до confirm → поздний confirm получает 409, `times_booked` не изменился
- [x] блокировка строки номера не получена за `LOCK_TIMEOUT` → 503 `ROOM_BUSY`, не 500
