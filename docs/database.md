# Базы данных

У каждого бизнес-сервиса своя база H2 2.x в памяти процесса: `jdbc:h2:mem:hotel` (Hotel) и
`jdbc:h2:mem:booking` (Booking). Общей базы и межбазовых внешних ключей нет: Booking хранит
`room_id` номера из базы Hotel как число, а Hotel хранит `booking_id` брони из базы Booking.
Согласованность между ними обеспечивает сага ([saga.md](saga.md)).

Схему создаёт Flyway, Hibernate её только сверяет (`spring.jpa.hibernate.ddl-auto: validate`,
[ADR-009](adr/ADR-009-schema-flyway-seeds.md)). Колонки минимальной схемы ТЗ названы точно как в
ТЗ; всё, что добавлено сверх ТЗ, помечено ниже и описано комментариями `COMMENT ON` в самой схеме.

## Миграции и профиль `demo`

| Файл | Что | Когда применяется |
|---|---|---|
| `<сервис>/src/main/resources/db/migration/V1__schema.sql` | таблицы, ограничения, индексы, комментарии | всегда (`spring.flyway.locations: classpath:db/migration`) |
| `<сервис>/src/main/resources/db/seed/V100__demo_data.sql` | демо-данные | только в профиле `demo` (добавляет `classpath:db/seed`) |

`spring.profiles.default: demo` в `application.yml` Hotel и Booking: без явного профиля сиды
загружаются. У Gateway тоже `spring.profiles.default: demo`, но базы у него нет — профиль только
включает DEBUG-строку `Route matched` на каждый запрос. Тесты запускаются с `@ActiveProfiles("test")` — активный профиль отменяет профиль по
умолчанию, поэтому тесты не зависят от сидов. Номер `V100` оставляет место для будущих миграций
схемы `V2…V99`, которые применятся раньше сидов.

## Hotel (`hotel-service`)

```mermaid
erDiagram
    HOTELS ||--o{ ROOMS : "hotel_id, ON DELETE CASCADE"
    ROOMS ||--o{ ROOM_RESERVATIONS : "room_id, ON DELETE CASCADE"

    HOTELS {
        BIGINT id PK
        VARCHAR name
        VARCHAR address
        VARCHAR city "сверх ТЗ"
        TIMESTAMP created_at "сверх ТЗ"
    }
    ROOMS {
        BIGINT id PK
        BIGINT hotel_id FK
        VARCHAR number "UNIQUE с hotel_id"
        BOOLEAN available
        INT times_booked
        INT capacity "сверх ТЗ"
        DECIMAL price_per_night "сверх ТЗ"
    }
    ROOM_RESERVATIONS {
        BIGINT id PK
        BIGINT room_id FK
        BIGINT booking_id "id брони в БД Booking"
        VARCHAR request_id UK "ключ попытки"
        DATE start_date
        DATE end_date
        VARCHAR status "ACTIVE или RELEASED"
        TIMESTAMP created_at
        TIMESTAMP released_at
    }
```

### `hotels`

| Колонка | Тип | Ограничения | Назначение |
|---|---|---|---|
| `id` | `BIGINT` | PK, identity | |
| `name` | `VARCHAR(200)` | NOT NULL | название |
| `address` | `VARCHAR(500)` | NOT NULL | адрес |
| `city` | `VARCHAR(100)` | NOT NULL | **сверх ТЗ**: фильтр `GET /api/hotels?city=` |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL, DEFAULT now | **сверх ТЗ**: момент создания (ставит приложение от бина `Clock`) |

Индекса по `city` нет: фильтр сравнивает `lower(city)`, чтобы не зависеть от регистра, а H2 не
строит индексы по выражениям — обычный индекс по колонке такой запрос лишь просматривает целиком.

### `rooms`

| Колонка | Тип | Ограничения | Назначение |
|---|---|---|---|
| `id` | `BIGINT` | PK, identity | |
| `hotel_id` | `BIGINT` | NOT NULL, FK `fk_rooms_hotel` → `hotels(id)` ON DELETE CASCADE | отель |
| `number` | `VARCHAR(20)` | NOT NULL | номер комнаты |
| `available` | `BOOLEAN` | NOT NULL, DEFAULT TRUE | **операционная** доступность (ремонт), а не занятость на даты |
| `times_booked` | `INT` | NOT NULL, DEFAULT 0, CHECK `>= 0` | число ACTIVE-резерваций номера ([ADR-007](adr/ADR-007-times-booked.md)) |
| `capacity` | `INT` | NOT NULL, DEFAULT 2, CHECK 1…10 | **сверх ТЗ**: вместимость, фильтр `minCapacity` |
| `price_per_night` | `DECIMAL(10,2)` | NOT NULL, CHECK `> 0` | **сверх ТЗ**: цена за ночь |

| Ограничение / индекс | Зачем |
|---|---|
| `uq_rooms_hotel_number UNIQUE (hotel_id, number)` | в одном отеле не бывает двух номеров «101» → 409 `ROOM_NUMBER_TAKEN` |
| `ck_rooms_times_booked CHECK (times_booked >= 0)` | счётчик не уходит в минус при компенсациях |
| `ck_rooms_capacity CHECK (capacity BETWEEN 1 AND 10)` | та же граница, что в валидации DTO |
| `ck_rooms_price CHECK (price_per_night > 0)` | цена положительна |
| `idx_rooms_recommend (available, times_booked, id)` | рекомендации: фильтр `available = true` и порядок `times_booked ASC, id ASC` |

### `room_reservations` (сверх ТЗ, вся таблица — [ADR-004](adr/ADR-004-reservations-saga.md))

Временные блокировки номеров на даты — то, что ставит `confirm-availability` и снимает `release`.
Интервал полуоткрытый `[start_date, end_date)`: день выезда свободен для следующего гостя.

| Колонка | Тип | Ограничения | Назначение |
|---|---|---|---|
| `id` | `BIGINT` | PK, identity | |
| `room_id` | `BIGINT` | NOT NULL, FK `fk_reservations_room` → `rooms(id)` ON DELETE CASCADE | номер |
| `booking_id` | `BIGINT` | NOT NULL, без FK | id брони в базе Booking; сверяется при повторе ключа |
| `request_id` | `VARCHAR(100)` | NOT NULL, UNIQUE | ключ попытки `"<bookingId>:<roomId>"` — идемпотентность confirm/release |
| `start_date`, `end_date` | `DATE` | NULL только у «надгробия» | период блокировки |
| `status` | `VARCHAR(10)` | NOT NULL, CHECK `ACTIVE`/`RELEASED` | ACTIVE — слот занят (в том числе в прошлом — история); RELEASED — снят |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | момент блокировки |
| `released_at` | `TIMESTAMP WITH TIME ZONE` | | момент снятия |

| Ограничение / индекс | Зачем |
|---|---|
| `uq_reservations_request UNIQUE (request_id)` | повтор confirm с тем же ключом не создаёт вторую резервацию; гонку двух повторов разрешает БД |
| `ck_reservations_status` | только `ACTIVE` / `RELEASED` |
| `ck_reservations_dates`: обе даты NULL **или** `end_date > start_date` | корректный период; «надгробие» без дат |
| `ck_reservations_active_has_dates`: ACTIVE ⇒ даты заданы | у действующей блокировки всегда есть период |
| `idx_reservations_overlap (room_id, status, start_date, end_date)` | поиск пересечения `start < :end AND end > :start` среди ACTIVE номера; поиск свободных номеров; статистика |

«Надгробие» — RELEASED-строка без дат, которую вставляет `release`, если резервации с этим ключом
ещё нет (confirm не дошёл или опоздал). Поздний confirm с тем же ключом увидит её и вернёт
409 `RESERVATION_RELEASED` вместо того, чтобы занять уже компенсированный слот.

## Booking (`booking-service`)

```mermaid
erDiagram
    USERS ||--o{ BOOKINGS : "user_id"

    USERS {
        BIGINT id PK
        VARCHAR username UK
        VARCHAR password "BCrypt-хэш"
        VARCHAR role "USER или ADMIN"
        TIMESTAMP created_at "сверх ТЗ"
    }
    BOOKINGS {
        BIGINT id PK
        BIGINT user_id FK
        BIGINT room_id "id номера в БД Hotel, без FK"
        DATE start_date
        DATE end_date
        VARCHAR status "PENDING, CONFIRMED, CANCELLED"
        TIMESTAMP created_at
        UUID request_id "сверх ТЗ, UNIQUE с user_id"
        BOOLEAN hotel_released "сверх ТЗ"
        TIMESTAMP updated_at "сверх ТЗ"
    }
```

### `users`

| Колонка | Тип | Ограничения | Назначение |
|---|---|---|---|
| `id` | `BIGINT` | PK, identity | claim `uid` в JWT |
| `username` | `VARCHAR(50)` | NOT NULL, `uq_users_username` UNIQUE | логин, claim `sub` → 409 `USERNAME_TAKEN` при дубликате |
| `password` | `VARCHAR(100)` | NOT NULL | только BCrypt-хэш, пароль в открытом виде не хранится |
| `role` | `VARCHAR(10)` | NOT NULL, `ck_users_role` ∈ `USER`, `ADMIN` | роль, claim `roles` |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | **сверх ТЗ**: момент регистрации, сортировка списка |

### `bookings`

| Колонка | Тип | Ограничения | Назначение |
|---|---|---|---|
| `id` | `BIGINT` | PK, identity | id брони; часть ключа попытки для Hotel |
| `user_id` | `BIGINT` | NOT NULL, FK `fk_bookings_user` → `users(id)` | владелец; из-за FK пользователя с бронями нельзя удалить → 409 `USER_HAS_BOOKINGS` |
| `room_id` | `BIGINT` | без FK | номер в базе Hotel; NULL, пока автоподбор не выбрал номер |
| `start_date`, `end_date` | `DATE` | NOT NULL, `ck_bookings_dates` `end_date > start_date` | период проживания `[start, end)` |
| `status` | `VARCHAR(10)` | NOT NULL, `ck_bookings_status` ∈ `PENDING`, `CONFIRMED`, `CANCELLED` | состояние саги |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | момент создания |
| `request_id` | `UUID` | NOT NULL | **сверх ТЗ**: ключ идемпотентности клиента |
| `hotel_released` | `BOOLEAN` | NOT NULL, DEFAULT FALSE | **сверх ТЗ**: Hotel подтвердил снятие блокировки; FALSE, пока у брони может существовать ACTIVE-резервация |
| `updated_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | **сверх ТЗ**: меняется при каждой смене статуса или `room_id`; по нему reaper находит зависшие PENDING |

| Ограничение / индекс | Зачем |
|---|---|
| `uq_bookings_user_request UNIQUE (user_id, request_id)` | повтор `POST /api/bookings` с тем же `requestId` возвращает ту же бронь (200), гонку двух повторов разрешает БД |
| `ck_bookings_confirmed_has_room`: CONFIRMED ⇒ `room_id IS NOT NULL` | подтверждённая бронь всегда указывает номер |
| `idx_bookings_user_created (user_id, created_at)` | «мои брони» с сортировкой по дате создания |
| `idx_bookings_reaper (status, hotel_released, updated_at)` | выборки reaper: PENDING старше минуты, CANCELLED с `hotel_released = false` |

## Соответствие схеме из ТЗ

| Таблица | Поля ТЗ (без изменений имён) | Добавлено |
|---|---|---|
| `users` | `id, username, password, role` | `created_at`; UNIQUE(`username`) |
| `bookings` | `id, user_id, room_id, start_date, end_date, status, created_at` | `request_id`, `hotel_released`, `updated_at`; UNIQUE(`user_id, request_id`); индексы; CHECK |
| `hotels` | `id, name, address` | `city`, `created_at` |
| `rooms` | `id, hotel_id, number, available, times_booked` | `capacity`, `price_per_night`; UNIQUE(`hotel_id, number`); FK `hotel_id` |
| `room_reservations` | — | вся таблица: занятость номеров по датам ведёт Hotel |

`rooms.available` по ТЗ — не занятость: занятость на даты определяется ACTIVE-строками
`room_reservations` ([ADR-004](adr/ADR-004-reservations-saga.md)).

## Демо-данные (профиль `demo`)

Сиды двух баз написаны по одной таблице, чтобы они сходились: каждой CONFIRMED-брони Booking
соответствует ACTIVE-резервация Hotel с тем же id брони (`room_reservations.booking_id`), номером
и датами, а `times_booked` номера равен числу его ACTIVE-резерваций. `request_id` у пары разные:
в Booking — клиентский UUID, в Hotel — ключ попытки `<bookingId>:<roomId>`. Даты — относительно дня запуска (`DATEADD('DAY', n, CURRENT_DATE)`).

Пользователи: `admin` / `admin12345` (ADMIN, id 1), `user1` / `user12345` (USER, id 2),
`user2` / `user12345` (USER, id 3). Отели: 1 «Северная звезда» (Москва), 2 «Невский берег»
(Санкт-Петербург), 3 «Волжская волна» (Казань).

| Номер (id) | Отель | Вместимость | Цена | `available` | `times_booked` |
|---|---|---|---|---|---|
| 101 (1) | 1 | 2 | 4500.00 | true | 2 |
| 102 (2) | 1 | 2 | 4500.00 | true | 1 |
| 103 (3) | 1 | 3 | 6000.00 | true | 0 |
| 104 (4) | 1 | 1 | 3000.00 | **false** (ремонт) | 0 |
| 201 (5) | 2 | 2 | 5200.00 | true | 3 |
| 202 (6) | 2 | 2 | 5200.00 | true | 1 |
| 203 (7) | 2 | 4 | 8000.00 | true | 0 |
| 204 (8) | 2 | 2 | 5200.00 | true | 0 |
| 301 (9) | 3 | 2 | 3800.00 | true | 1 |
| 302 (10) | 3 | 2 | 3800.00 | true | 0 |
| 303 (11) | 3 | 3 | 4900.00 | true | 0 |
| 304 (12) | 3 | 1 | 2500.00 | true | 0 |

Брони Booking ↔ резервации Hotel (одна строка — запись в обеих базах):

| Бронь | Пользователь | Номер (id) | Даты, дней от сегодня | `bookings.status` | `hotel_released` | `room_reservations`: `request_id`, статус |
|---|---|---|---|---|---|---|
| 1 | user1 | 101 (1) | −20 … −17 | CONFIRMED | false | `1:1`, ACTIVE |
| 2 | user1 | 101 (1) | +10 … +13 | CONFIRMED | false | `2:1`, ACTIVE |
| 3 | user2 | 102 (2) | −10 … −8 | CONFIRMED | false | `3:2`, ACTIVE |
| 4 | user2 | 201 (5) | −15 … −12 | CONFIRMED | false | `4:5`, ACTIVE |
| 5 | user1 | 201 (5) | −5 … −3 | CONFIRMED | false | `5:5`, ACTIVE |
| 6 | user2 | 201 (5) | +3 … +6 | CONFIRMED | false | `6:5`, ACTIVE |
| 7 | user1 | 202 (6) | +20 … +22 | CONFIRMED | false | `7:6`, ACTIVE |
| 8 | user2 | 103 (3) | +5 … +7 | CANCELLED | true | `8:3`, RELEASED |
| 9 | user1 | 301 (9) | −7 … −4 | CONFIRMED | false | `9:9`, ACTIVE |

`bookings.request_id` брони *n* — UUID `00000000-0000-0000-0000-00000000000n`. Прошлые брони —
CONFIRMED: это история для статистики загрузки. После вставки сиды сдвигают identity всех таблиц
на 100 (`ALTER TABLE … ALTER COLUMN id RESTART WITH 100`): H2 не продвигает счётчик при явных id,
и первая новая запись упала бы на дубликате ключа.

Что на этих данных видно — [scenarios.md](scenarios.md).
