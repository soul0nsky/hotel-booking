# ADR-001. RESTful-пути вместо списка эндпойнтов ТЗ

**Статус:** принято (2026-10-23) · **Критерии:** 3, 10, 11, 14

## Контекст
ТЗ даёт «примерную структуру эндпойнтов» (ТЗ, раздел об эндпойнтах Booking Service). Для
Booking Service она нарушает правила REST из курса (существительные во множественном числе,
id в пути): `POST /user/auth` (глагол), `DELETE /user` без id, `/booking` и `/bookings`
для одного ресурса. Кроме того, Gateway маршрутизирует `/api/bookings/**` (ТЗ, раздел об API Gateway), а пути
Booking начинаются с `/user` и `/booking` — без переписывания пути они не сходятся.
Маршрут для `/api/rooms/**` в ТЗ не указан (там же), хотя эндпойнты номеров есть (ТЗ, раздел
об эндпойнтах Hotel Management Service).

## Решение
Пути строятся по REST и одинаковы на Gateway и в сервисе (без StripPrefix/RewritePath).

| ТЗ | Наш путь | Роль | Сервис |
|---|---|---|---|
| `POST /user/register` | `POST /api/auth/register` | anonymous | Booking |
| `POST /user/auth` | `POST /api/auth/login` | anonymous | Booking |
| `POST /user` | `POST /api/users` | ADMIN | Booking |
| `PATCH /user` | `PATCH /api/users/{id}` | ADMIN | Booking |
| `DELETE /user` | `DELETE /api/users/{id}` | ADMIN | Booking |
| — | `GET /api/users`, `GET /api/users/{id}` | ADMIN | Booking |
| `POST /booking` | `POST /api/bookings` | USER | Booking |
| `GET /bookings` | `GET /api/bookings?page=&size=` | USER (только свои) | Booking |
| — (ТЗ, раздел об алгоритме рекомендаций: «Booking возвращает список номеров по times_booked») | `GET /api/bookings/recommendations` — прокси Hotel `/recommend` | USER, ADMIN | Booking |
| `GET /booking/{id}` | `GET /api/bookings/{id}` | USER (только свою) | Booking |
| `DELETE /booking/{id}` | `DELETE /api/bookings/{id}` | USER (только свою) | Booking |
| `POST /api/hotels` | без изменений | ADMIN | Hotel |
| `GET /api/hotels` | без изменений, + пагинация/фильтр по городу/сортировка | USER, ADMIN | Hotel |
| — (ТЗ, раздел о Hotel Management Service: CRUD) | `GET /api/hotels/{id}`, `PATCH /api/hotels/{id}`, `DELETE /api/hotels/{id}` | GET — USER, ADMIN; запись — ADMIN | Hotel |
| `POST /api/rooms` | без изменений | ADMIN | Hotel |
| `GET /api/rooms` | без изменений, + `startDate`/`endDate`/`hotelId`, пагинация (ADR-004) | USER, ADMIN | Hotel |
| — (там же: CRUD) | `GET /api/rooms/{id}`, `PATCH /api/rooms/{id}`, `DELETE /api/rooms/{id}` | GET — USER, ADMIN; запись — ADMIN | Hotel |
| `GET /api/rooms/recommend` | без изменений, + обязательные `startDate`/`endDate` | USER, ADMIN, SERVICE | Hotel |
| — (там же: статистика) | `GET /api/hotels/stats`, `GET /api/hotels/{id}/stats?from=&to=` (ADR-007) | ADMIN | Hotel |
| `/api/rooms/{id}/confirm-availability`, `/release` | без изменений | SERVICE (ADR-003) | Hotel |

`DELETE` номера/отеля с ACTIVE-резервациями на будущие даты → 409 (нельзя удалить занятое).
Блок INTERNAL-путей на Gateway учитывает варианты написания (`/release/`, двойные слэши,
регистр) — проверяется тестами Gateway (`InternalPathBlockTest`, `InternalPathBlockFilterTest`).

Маршруты Gateway: `/api/auth/**`, `/api/users/**`, `/api/bookings/**` → `lb://booking-service`;
`/api/hotels/**`, `/api/rooms/**` → `lb://hotel-service`; INTERNAL-пути блокируются (ADR-003).

Регистрация (`/api/auth/register`) открыта анонимно: в ТЗ (раздел об эндпойнтах Booking
Service) роль «USER» у register/auth означает «создаётся пользователь с ролью USER», вызвать её до получения токена невозможно.

## Последствия
- README содержит эту таблицу соответствия — проверяющий сверяет с ТЗ без догадок.
- Пагинация (Spring `Pageable`, `page`/`size`/`sort`) — на всех списках: `GET /api/bookings`,
  `/api/users`, `/api/hotels`, `/api/rooms` (критерии 3 и 4).
- ADMIN читает всё, что читает USER (иерархия ролей не используется — роли перечисляются явно).

## Отклонено
- Дословные пути ТЗ + `StripPrefix` на Gateway — нарушает REST-правила самого курса.
