# ADR-009. Схема БД и сиды: Flyway, сиды отдельной локацией

**Статус:** принято (2026-10-28; DDL проверен исполнением на H2 2.3.232) · **Критерии:** 8, 9, 15

## Контекст
Минимальные таблицы — :142–150; разрешено расширять (:152). Рубрика 8: расширенная схема
(доп. поля, индексы, связи) **и её документирование** (:260). Рубрика 9: предзаполнение под
сценарии тестирования и демонстрации (:268). Рубрика 15: тесты независимы от окружения (:316).

## Решение
- Каждый сервис — Flyway; `spring.jpa.hibernate.ddl-auto=validate` (Hibernate сверяет сущности со
  схемой, но не создаёт её).
- Схема: `db/migration/V1__schema.sql` — таблицы, FK, индексы, CHECK-ограничения
  (`end_date > start_date`, `status IN (...)`), комментарии.
- Колонки минимальной схемы — **точно как в ТЗ** (имена snake_case):

  | Таблица | Поля ТЗ (:144–150) | Добавлено нами |
  |---|---|---|
  | `users` | `id, username, password, role` | `created_at`; UNIQUE(`username`) |
  | `bookings` | `id, user_id, room_id, start_date, end_date, status, created_at` | `request_id`, `hotel_released`, `updated_at`; UNIQUE(`user_id, request_id`); индекс (`user_id, created_at`) |
  | `hotels` | `id, name, address` | `city`, `created_at` |
  | `rooms` | `id, hotel_id, number, available, times_booked` | `capacity`, `price_per_night`; UNIQUE(`hotel_id, number`); FK `hotel_id` |
  | `room_reservations` | — (ADR-004) | вся таблица |

  `bookings.user_id` — FK на `users`; `bookings.room_id` — **без FK** (номер в другой БД).
- Сиды: `db/seed/V100__demo_data.sql`, подключаются локацией `spring.flyway.locations` только
  в профиле `demo`. Включение: `spring.profiles.default=demo` в `application.yml`; все тесты
  явно `@ActiveProfiles("test")` (активный профиль отменяет профиль по умолчанию) — это
  обязательное правило тестов проекта.
- Сиды под сценарии: 3 отеля, ~12 номеров, 1 номер `available = false` (ремонт), пользователи
  `admin`/`user1`/`user2` с BCrypt-паролями (пароли — в README), брони в разных статусах.
- **Согласованность сидов между БД** (инвариант ADR-007 `times_booked` = число ACTIVE):
  - Hotel: на каждый ненулевой `times_booked` — ровно столько ACTIVE-строк `room_reservations`
    (разные `times_booked` дают видимую сортировку рекомендаций);
  - Booking: у CONFIRMED-брони сидов и её ACTIVE-резервации в Hotel общий id брони
    (`bookings.id` = `room_reservations.booking_id`, ключ попытки `room_reservations.request_id` = `<bookingId>:<roomId>`), `room_id` и даты;
    `request_id` у них разные — в Booking это клиентский UUID, в Hotel — ключ попытки.
    CANCELLED — без ACTIVE-резервации (у сида — RELEASED). Таблица соответствия — в
    [`docs/database.md`](../database.md).
- Документация схемы — [`docs/database.md`](../database.md): ER-диаграмма (Mermaid) + таблица полей.

## Отклонено
- `ddl-auto=update` + `data.sql` — схема не версионируется, индексы и ограничения неявны.
- Сиды в тестах — тесты зависят от данных, ломаются при правке сидов.
