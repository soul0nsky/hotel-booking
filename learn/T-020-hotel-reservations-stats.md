# T-020 — Hotel: confirm-availability / release (INTERNAL), статистика загрузки: разбор

> Тикет: `work/tasks/T-020-hotel-reservations-stats.md` · Исполнитель: облачная сессия Claude Code (opus), cloud ·
> Коммит в main: ещё не в `main`; ветка `feat/hotel-reservations` @ `48e4858` слита в `feat/wave2` коммитом
> `4362acc merge feat/hotel-reservations` · Дата: 2026-10-28

Ссылки даны по коду ветки `origin/feat/hotel-reservations`. Префикс
`hotel-service/src/main/java/ru/mifi/hotelbooking/hotel/` сокращён до `hotel/…`. Это вторая половина
межсервисного вызова: клиентская сторона (Feign, Retry, ключ попытки) разобрана в T-005.

## Что сделано

| Файл | Что это | Зачем |
|---|---|---|
| `hotel/controller/ReservationController.java:22-96` | `POST /api/rooms/{id}/confirm-availability` и `/release`, `@PreAuthorize("hasRole('SERVICE')")` | шаги саги на стороне Hotel, только для сервисного токена Booking |
| `hotel/service/impl/ReservationTransactions.java:37-174` | транзакции `confirm` и `release` под блокировкой строки номера | нет двойных броней, идемпотентность по `request_id`, «надгробие» |
| `hotel/service/impl/ReservationServiceImpl.java:22-95` | нетранзакционная обёртка: ловит нарушение UNIQUE и повторяет в **новой** транзакции | гонка двух вставок с одним ключом заканчивается ответом «повтор», а не 500 |
| `hotel/repository/RoomRepository.java:19-21` | `findLockedById` с `@Lock(PESSIMISTIC_WRITE)` | `SELECT … FOR UPDATE` на строку номера |
| `hotel/repository/RoomReservationRepository.java` (+`findByRequestId`, `existsActiveOverlap`) | поиск по ключу попытки и проверка полуоткрытого пересечения дат | шаги 2 и 5 контракта |
| `hotel/exception/GlobalExceptionHandler.java:54-66` | `PessimisticLockingFailureException` → 503 `ROOM_BUSY` + `Retry-After: 1` | ожидание блокировки дольше `LOCK_TIMEOUT` → «занято, повторите» |
| `hotel-service/src/main/resources/application.yml` | `LOCK_TIMEOUT=1000` в URL H2, `forward-headers-strategy: framework` | 1000 мс меньше read-timeout Booking (2000 мс) |
| `hotel/controller/HotelStatsController.java:48-70`, `hotel/service/impl/StatsServiceImpl.java:27-129` | `GET /api/hotels/{id}/stats` и `/api/hotels/stats` (ADMIN) | статистика загрузки, топ и анти-топ номеров |
| `hotel/repository/RoomRepository.java:105-143`, `HotelRepository` | native-SQL агрегаты занятых ночей, JPQL-проекции топ-5 | считать в БД, а не тащить брони в память |
| `hotel/config/SecurityConfig.java:29-60`, `hotel/config/SecurityErrorHandler.java` | открытые пути документации, `ErrorDto` для 401/403 | ред. 28.10: агрегатор Swagger, единый формат |
| `hotel/service/impl/HotelServiceImpl.java:78-80, 96` | DELETE отеля сначала блокирует строку отеля; `escapeLike` для `%`/`_` | доработки T-010 по ревью волны 1 |
| `hotel/controller/SpikeController.java` | удалена заглушка `POST /api/rooms/{id}/release` без проверки роли | закрыта дыра «USER → 200» (F4 ревью T-005) |
| `hotel-service/src/test/java/…/integration/ReservationIntegrationTest.java` и др. | 170 тестов модуля (было 102) | конкурентность, идемпотентность, надгробие, 503, роли, статистика |

## Зачем

- Требование ТЗ: `session_work.md:137` — «POST /api/rooms/{id}/confirm-availability — подтвердить доступность номера
  на запрошенные даты (временная блокировка слота на указанный период…) (INTERNAL)».
- Требование ТЗ: `session_work.md:138` — «POST /api/rooms/{id}/release — компенсирующее действие: снять временную
  блокировку слота (INTERNAL)».
- Требование ТЗ: `session_work.md:104` — «Операции должны быть идемпотентными: повторная обработка одного запроса… не создаёт
  дубликатов и не приводит к повторной смене доступности номера… используется корреляционный идентификатор (например, requestId)».
- Требование ТЗ: `session_work.md:107` — «при конкурентных попытках бронирования одного и того же номера на пересекающиеся
  даты система должна корректно отказывать без создания дубликатов (возврат 409…)».
- Требование ТЗ: `session_work.md:89` — «Hotel Service ведёт статистику (количество бронирований номера)» и
  `session_work.md:83` — «Просмотр статистики загруженности номеров».
- Критерий рубрики: №1 — уровень 5 (5 баллов) «Обработка параллельных бронирований и идемпотентность; корректная работа
  под нагрузкой…» (сторона Hotel).
- Критерий рубрики: №2 — Hotel-сторона саги: подтверждение и откат, от которых зависят уровни 4–5.
- Критерий рубрики: №4 — уровень 5 «Фильтры/сортировки, расширенная аналитика» (статистика + доработки фильтров T-010).
- Критерий рубрики: №6 — роль SERVICE на INTERNAL-путях через `@PreAuthorize`.

## Как работает

### Шаг confirm: всё под одной блокировкой

`hotel/service/impl/ReservationTransactions.java:37-52`:

```java
@Transactional
public ReservationResponse confirm(Long roomId, ConfirmAvailabilityRequest request) {
  Room room = lockRoom(roomId);
  var existing = reservationRepository.findByRequestId(request.requestId());
  if (existing.isPresent()) {
    return repeatedConfirm(roomId, request.bookingId(), existing.get());
  }
  if (!room.getAvailable()) {
    ...
    throw ConflictException.roomUnavailable(roomId);
  }
  if (reservationRepository.existsActiveOverlap(roomId, request.startDate(), request.endDate())) {
    ...
    throw ConflictException.roomAlreadyBooked(roomId, request.startDate(), request.endDate());
  }
```

Порядок проверок по контракту `api-hotel.md`:

```
1. lockRoom: SELECT … FOR UPDATE строки номера          → нет номера: 404 ROOM_NOT_FOUND
2. найти резервацию по request_id
     ├─ чужой booking_id (или номер)                     → 409 ROOM_ALREADY_BOOKED
     ├─ RELEASED (надгробие)                             → 409 RESERVATION_RELEASED
     └─ ACTIVE своя                                      → 200, та же резервация, без изменений
3. rooms.available = false                               → 409 ROOM_UNAVAILABLE
4. пересечение с ACTIVE на эти даты                      → 409 ROOM_ALREADY_BOOKED
5. INSERT ACTIVE + times_booked + 1                      → 200
```

Почему поиск по `request_id` стоит **после** блокировки (комментарий `:35-36`). Booking не дождался ответа
(тайм-аут) и повторил тот же запрос. Первый вызов ещё держит блокировку. Повтор ждёт его, потом видит уже
созданную резервацию со своим ключом и отвечает 200. Если бы поиск шёл до блокировки, повтор не нашёл бы
ещё не зафиксированную запись и упёрся бы в пересечение, то есть в собственную бронь как в «чужую».

`lockRoom` (`:172-174`) вызывает `RoomRepository.findLockedById` (`hotel/repository/RoomRepository.java:19-21`):

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("select r from Room r where r.id = :id")
Optional<Room> findLockedById(@Param("id") Long id);
```

Все confirm и release одного номера выстраиваются в очередь на этой строке. Поэтому `times_booked` меняется
без гонки (`:67`, `:104`): чтение и запись идут под той же блокировкой.

Пересечение полуоткрытое (`hotel/repository/RoomReservationRepository.java`, `existsActiveOverlap`):
`rr.startDate < :endDate and rr.endDate > :startDate`. Интервал `[start, end)`: выезд в день чужого заезда
пересечением не считается.

### Шаг release и «надгробие»

`hotel/service/impl/ReservationTransactions.java:78-104`: ACTIVE → RELEASED, `released_at` из `Clock`,
`times_booked = max(0, times_booked − 1)`. Повтор release по RELEASED возвращает 200 без изменений.

Сложный случай — release пришёл, **а резервации ещё нет** (`:142-156`):

```java
// «надгробие»: confirm, дошедший после release (тайм-аут Booking), увидит RELEASED и не
// воскресит слот (ADR-004)
private ReservationResponse insertTombstone(Room room, ReleaseRequest request) {
  RoomReservation tombstone = newReservation(room, request.bookingId(), request.requestId());
  tombstone.setStatus(ReservationStatus.RELEASED);
  tombstone.setReleasedAt(clock.instant());
  reservationRepository.saveAndFlush(tombstone);
```

Сценарий: Booking отправил confirm, не дождался ответа (тайм-аут), запустил компенсацию release. Release дошёл
до Hotel раньше, чем «застрявший» confirm. Без надгробия release ответил бы «нечего снимать», а поздний confirm
создал бы ACTIVE-резервацию для брони, которую Booking уже отменил: слот занят навсегда. С надгробием поздний
confirm на шаге 2 находит RELEASED по своему `request_id` и получает 409 `RESERVATION_RELEASED`.

### Гонка вставок и новая транзакция

Два запроса с одним ключом, но на **разные** номера, блокируют разные строки и могут одновременно дойти до
INSERT. Второй упадёт на `UNIQUE (request_id)` (`V1__schema.sql:37`). После ошибки flush текущая транзакция
помечена rollback-only, перечитать в ней уже нельзя. Поэтому транзакционный код вынесен в отдельный бин,
а ловит ошибку нетранзакционный `ReservationServiceImpl` (`hotel/service/impl/ReservationServiceImpl.java:69-94`):

```java
try {
  return attempt.get();
} catch (DataIntegrityViolationException ex) {
  if (!isRequestIdViolation(ex)) {
    throw ex;
  }
  log.info(
      "{} room {} booking {} request {}: duplicate request_id, re-reading in new transaction",
      step, roomId, bookingId, requestId);
  return attempt.get();
}
```

Второй вызов `attempt.get()` идёт через прокси `ReservationTransactions`, то есть открывает новую транзакцию.
Он находит запись по `request_id` и отвечает как на повтор. Почему отдельный бин, а не private-метод: `@Transactional`
работает через прокси Spring AOP, и вызов метода изнутри того же класса прокси обходит (`module_01:3412+`).
Ревьюер проверил это временным тестом: 30 прогонов, 29 реальных нарушений UNIQUE, ни одного 500.

### Блокировка дольше лимита → 503 ROOM_BUSY

В URL H2 задано `LOCK_TIMEOUT=1000` (`hotel-service/src/main/resources/application.yml:12-13`). Кто ждёт
блокировку дольше секунды, получает `CannotAcquireLockException` (подкласс `PessimisticLockingFailureException`).
Обработчик превращает его в ответ (`hotel/exception/GlobalExceptionHandler.java:54-66`):

```java
@ExceptionHandler(PessimisticLockingFailureException.class)
public ResponseEntity<ErrorDto> handleLockTimeout(
    PessimisticLockingFailureException ex, HttpServletRequest request) {
  log.warn("Row lock not acquired on {} {}", request.getMethod(), request.getRequestURI());
  ResponseEntity<ErrorDto> response =
      build(ErrorCode.ROOM_BUSY, "Room is busy, retry later", request, null);
  return ResponseEntity.status(response.getStatusCode())
      .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
      .contentType(MediaType.APPLICATION_JSON)
      .body(response.getBody());
}
```

Числа согласованы между сервисами: 1000 мс в Hotel < 2000 мс read-timeout в Booking. Booking получает быстрый
503, а не тайм-аут, и `HotelErrorMapper` из T-005 считает 503 временным сбоем и повторяет.

### Тест конкурентности

`hotel-service/src/test/java/ru/mifi/hotelbooking/hotel/integration/ReservationIntegrationTest.java:92-115`:

```java
int threads = 10;
CountDownLatch start = new CountDownLatch(1);
List<Future<String>> futures = new ArrayList<>();
for (long bookingId = 1; bookingId <= threads; bookingId++) {
  // у всех общая ночь day(10), концы разные — пересечение, а не одинаковый запрос
  var request = confirmRequest(bookingId, day(10), day(11 + (int) (bookingId % 3)));
  futures.add(executor.submit(startingTogether(start, () -> confirmOutcome(request))));
}
// when
start.countDown();
List<String> outcomes = collect(futures);
// then
assertThat(countBy(outcomes))
    .containsOnly(Map.entry(OK, 1L), Map.entry("ROOM_ALREADY_BOOKED", 9L));
```

`CountDownLatch(1)` — «стартовый пистолет»: все 10 задач ждут `countDown()` и стартуют одновременно, поэтому
гонка действительно возникает. Исход каждой задачи собирается из `Future`, пустых `catch` нет, так что
неожиданное исключение не потеряется. Проверяется результат: ровно 1 ACTIVE, 9 × 409, `times_booked = 1`.

### Статистика

`hotel/service/impl/StatsServiceImpl.java:87-98` — период `[from, to)`: `to` по умолчанию сегодня (из `Clock`),
`from` по умолчанию `to − 30 дней`; `to > from` и не больше 366 дней, иначе 400. Занятые ночи считает SQL
(`hotel/repository/RoomRepository.java:107-125`):

```sql
COALESCE(SUM(DATEDIFF('DAY',
    GREATEST(rr.start_date, CAST(:from AS DATE)),
    LEAST(rr.end_date, CAST(:to AS DATE)))), 0) AS occupiedNights
FROM rooms r
LEFT JOIN room_reservations rr
  ON rr.room_id = r.id AND rr.status = 'ACTIVE'
 AND rr.start_date < :to AND rr.end_date > :from
```

`GREATEST/LEAST` обрезают бронь по границам периода. `LEFT JOIN` оставляет номера без броней (с нулём ночей),
из них получается `idleRooms`. `occupancyRate = occupied / (rooms × nights)`, 4 знака, `HALF_UP`. Для отеля без
номеров — 0, а не деление на ноль (`StatsServiceImpl.java:119-126`). Топ-5 и анти-топ-5 — JPQL-проекции
`select new …RoomRank(...)` (`RoomRepository.java:127-143`), анти-топ только среди `available = true`. На демо-сидах
ревьюер получил для отеля 2: у номера 201 занято 5 ночей, `idleRooms = [202, 203, 204]`, как в `seeds.md`.

### Связь с курсом

- `module_06:157`: сага — согласованность через последовательность локальных транзакций и компенсаций, ACID
  между сервисами нет. Здесь каждый шаг Hotel — своя `@Transactional`, а release — компенсация.
- `module_01:3420+`: `@Transactional`, `PlatformTransactionManager`, propagation/isolation. Отдельный бин
  `ReservationTransactions` нужен ровно из-за того, что `@Transactional` — прокси.
- `module_02:831-845`: стартер Data JPA даёт Hibernate и `@Transactional`; репозиторий `extends JpaRepository`.
  Здесь к нему добавлены `@Lock`, `@Query` и native-запросы.
- `module_03:82-92`: идемпотентность — у HTTP-методов (POST не идемпотентен). Здесь POST сделан идемпотентным
  на уровне приложения через ключ `requestId`.
- `module_03:240-266`: 409 в лекции упомянут один раз (ловушка 9 карты курса), 503 — «сервис недоступен».
- `module_05:539-568`: `@PreAuthorize("hasRole('SERVICE')")` — та же методная безопасность, роль просто третья.

## Решения агента

| Решение | Альтернативы | Почему так |
|---|---|---|
| Пессимистическая блокировка строки номера (`PESSIMISTIC_WRITE`) | оптимистическая (`@Version`) + ретраи; уникальный индекс по датам | ADR-004: интервалы дат не выразить UNIQUE-ограничением; блокировка даёт и порядок повторов, и корректный `times_booked` |
| Поиск по `request_id` **под** блокировкой | до блокировки | отклонённый вариант ADR-004: повтор увидел бы свою ещё не зафиксированную бронь как чужую |
| «Надгробие» RELEASED без дат | «release ничего не нашёл → 200» | поздний confirm после компенсации не воскрешает слот |
| Отдельный бин `ReservationTransactions` + нетранзакционный сервис | `REQUIRES_NEW` внутри одного класса; ловить в той же транзакции | после ошибки flush транзакция rollback-only; самовызов обходит прокси |
| Нарушение UNIQUE распознаётся по имени ограничения в тексте ошибки | `ConstraintViolationException#getConstraintName()` | работает на H2 2.x, но хрупко (F4) |
| `isForeign` сверяет `booking_id` **и** `room_id` | только `booking_id` (контракт) | вторая линия защиты; поведение безопасное, но вне контракта (F7) |
| `LOCK_TIMEOUT=1000` < read-timeout Booking 2000 | дефолт H2 | Booking получает быстрый 503 и ретраит, а не ловит тайм-аут |
| Статистика native-SQL агрегатами | загрузить брони и посчитать в Java | данные не тащатся в память; одна строка на номер |
| Блок DELETE отеля: сначала строка отеля, потом номера в порядке `id` | блокировать только номера | два DELETE одного отеля встречаются на одной строке; одинаковый порядок исключает взаимную блокировку (`RoomRepository.java:23-26`) |

## Что поймал ревью

Ревью: облачная сессия, opus `--effort high`, `review/hotel-reservations` @ `dbab694`. Итог: «можно сливать»,
блокеров нет, конфликтов с T-005, T-012, T-013 нет. Ревьюер проверял по HTTP на демо-сидах с токенами SERVICE,
ADMIN и USER, подписанными через openssl.

| Finding | Как исправлено |
|---|---|
| F1 — контракт противоречит сам себе: в сводке у release нет 409, а в подробном разделе есть | открыто, контракт v1.1 (код следует подробному разделу) |
| F2 (портит) — решение 404 `ROOM_NOT_FOUND` в confirm/release не логируется (`ReservationTransactions.java:172-173`) | по логу — «правка при слиянии»; в `feat/wave2` код Hotel не менялся: **не закрыто** |
| F3 (портит) — нет тестов 401 на 4 новых пути (`confirm`, оба `stats`; у `release` только статус) | по логу — «правка при слиянии»; **не закрыто** |
| F4 — UNIQUE распознаётся по тексту сообщения СУБД; интеграционного теста гонки ключа нет | открыто, T-090 |
| F5 — один ROOM_BUSY пишется в лог дважды (INFO в сервисе + WARN в обработчике); неудачные имена методов | открыто, T-090 |
| F6 — `confirm` (39 строк) и `release` (33) длиннее нормы ~25 строк | открыто, T-090 |
| F7 — `isForeign` сверяет ещё `room_id`, этого нет в контракте и тестах | открыто, контракт v1.1 |
| F8 — в Hotel открыт `POST /api/auth/**`, хотя эндпойнтов входа там нет (`SecurityConfig.java:45`) | по логу — «правка при слиянии»; в `feat/wave2` правило на месте: **не закрыто** |
| F9 — `/actuator/health` и `/info` открыты, но actuator в Hotel появится только с T-005 | actuator пришёл со слиянием T-005; `info` по-прежнему надо выставить через `exposure.include` — проверить |

## Оркестрация в этом тикете

- **Облачная сессия по умолчанию**, самый крупный тикет волны (4 коммита, 49 файлов, +2726 строк). Ветка от
  `feat/wave1` @ `a638a81`, граница — `hotel-service/**`.
- **Распределение зон в волне.** Код Hotel принадлежит только T-020: T-005 трогал в Hotel только `pom.xml` и yml
  трассировки. Поэтому пробное слияние с T-005 прошло без конфликтов, а в `application.yml` ключи `server.*`
  (T-020) и `management/logging` (T-005) слились автоматически.
- **Заморозка контракта** — главная причина, по которой две независимые сессии сошлись: DTO
  `ConfirmAvailabilityRequest`/`ReleaseRequest`/`ReservationResponse` в Booking (T-005) и в Hotel (T-020)
  совпали поле в поле, пути Feign совпали с путями контроллера, а 503 `ROOM_BUSY` клиент T-005 уже умел ретраить.
- **Ред. 28.10** перенесла в тикет хвосты ревью волны 1 (T-010: даты при `available=false`, блокировка отеля,
  экранирование LIKE) и общие пункты безопасности, те же, что у T-013.
- **Независимое ревью облаком, effort high.** Сильная сторона этого ревью — проверка, которую тесты ветки не
  делали: временный тест «один ключ на два номера» реально воспроизвёл нарушение UNIQUE (29 из 30) и показал
  0 × 500. Так ревьюер проверяет утверждение кода, а не верит комментарию. Временный тест удалён.
- **Повторный запуск ревью.** Первый запуск не вернул ссылку, ревью запущено повторно с пометкой «если есть
  дубль — остановить». Это техника защиты от двойного расхода облачных сессий.
- **Что было бы лучше.** F2, F3, F8 — мелкие правки, но помечены «при слиянии» и в `feat/wave2` не сделаны.
  Их стоило дать коротким fix-коммитом в саму ветку до слияния, пока контекст свежий.

## Проверь себя

1. Почему confirm ищет резервацию по `request_id` после `SELECT … FOR UPDATE`, а не до?
2. Что произойдёт без «надгробия», если release дошёл до Hotel раньше «застрявшего» confirm?
3. Почему повтор после нарушения UNIQUE нельзя сделать в той же транзакции и почему его нельзя вынести в private-метод того же класса?
4. Зачем `LOCK_TIMEOUT` H2 (1000 мс) меньше read-timeout Feign в Booking (2000 мс)? Что изменится, если сделать наоборот?
5. (в стиле итогового теста) Что делает аннотация `@Transactional` на методе Spring-бина?
   - а) Создаёт новый экземпляр бина на каждый вызов метода
   - б) Выполняет метод в транзакции: фиксирует изменения при успешном завершении и откатывает при исключении
   - в) Кэширует результат метода в памяти
   - г) Запускает метод в отдельном потоке

<details><summary>Ответы</summary>

1. Под блокировкой повтор того же ключа ждёт, пока первый вызов зафиксирует свою резервацию, и затем находит
   её как «свою» (200). Без блокировки он мог бы её не увидеть, дойти до проверки пересечения и получить 409
   на собственную бронь.
2. Release ответил бы «нечего снимать», затем поздний confirm создал бы ACTIVE-резервацию для брони, которую
   Booking уже перевёл в CANCELLED: номер оказался бы занят без брони, и `times_booked` вырос бы.
3. После ошибки flush Hibernate помечает транзакцию rollback-only, любые дальнейшие операции в ней откатятся.
   `@Transactional` работает через прокси, а вызов `this.method()` изнутри класса прокси обходит, и новая
   транзакция не откроется. Поэтому транзакции вынесены в отдельный бин `ReservationTransactions`.
4. Чтобы Booking получил быстрый ответ 503 `ROOM_BUSY` (временный сбой, ретраится с паузой). Если блокировка
   ждёт дольше read-timeout, Booking сначала получит тайм-аут, а Hotel ещё может выполнить запрос после него.
   Повтор при этом спасает идемпотентный ключ, но каждая попытка тратит полные 2 с.
5. б) (`module_01:3420+` — `@Transactional`, `PlatformTransactionManager`).
</details>
