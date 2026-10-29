# Сценарии проверки через Gateway

Пошаговая проверка системы руками: команды `curl` через Gateway `http://localhost:8080` и ожидаемые
ответы (статус и ключевые поля). Данные — демо-сиды профиля `demo`
([database.md](database.md#демо-данные-профиль-demo)). Сценарии рассчитаны на запуск по порядку
на свежезапущенных сервисах: некоторые шаги меняют данные (например, `times_booked`).

## 0. Подготовка

Запустите все четыре модуля ([README](../README.md#сборка-и-запуск)), для сценария трассировки —
с логами в файлы `/tmp/hb-logs/{eureka,hotel,booking,gateway}.log`. Дождитесь
`curl -s localhost:8080/actuator/health` → `{"status":"UP"}`; если запросы к API отвечают
`503 SERVICE_UNAVAILABLE`, Gateway ещё не получил реестр Eureka — повторите через 30 с.

```bash
G=http://localhost:8080
JSON='Content-Type: application/json'
D() { jq -nr --argjson n "$1" 'now + $n * 86400 | strflocaltime("%Y-%m-%d")'; }   # дата через N дней
login() {
  curl -s -X POST $G/api/auth/login -H "$JSON" \
    -d "{\"username\":\"$1\",\"password\":\"$2\"}" | jq -r .accessToken
}
command -v uuidgen >/dev/null || uuidgen() { cat /proc/sys/kernel/random/uuid; }   # Linux без uuidgen
```

Даты в запросах считаются от сегодняшнего дня, как и даты броней в сидах. Ответы ниже сокращены
до ключевых полей; `timestamp`, `traceId` и токены у вас будут свои.

## 1. Вход и токены

```bash
curl -s -X POST $G/api/auth/login -H "$JSON" \
  -d '{"username":"admin","password":"admin12345"}' | jq '{tokenType, expiresIn}'
```

**200** `{"tokenType":"Bearer","expiresIn":3600}` и поле `accessToken` (JWT RS256).

```bash
ADMIN_TOKEN=$(login admin admin12345)
TOKEN=$(login user1 user12345)          # USER, id 2
USER2_TOKEN=$(login user2 user12345)    # USER, id 3
```

Неверный пароль и несуществующий логин дают одинаковый ответ — по нему нельзя узнать, есть ли логин:

```bash
curl -s -X POST $G/api/auth/login -H "$JSON" -d '{"username":"admin","password":"wrong"}'
curl -s -X POST $G/api/auth/login -H "$JSON" -d '{"username":"nobody","password":"whatever"}'
```

Оба — **401** `{"status":401,"error":"INVALID_CREDENTIALS","message":"Invalid username or password",…}`.

## 2. Регистрация

```bash
curl -s -i -X POST $G/api/auth/register -H "$JSON" \
  -d '{"username":"alice","password":"alice12345"}'
```

**201**, тело `AuthResponse` с токеном: пользователь создан с ролью USER и сразу вошёл.
Повтор той же команды — **409** `USERNAME_TAKEN`. Невалидные данные:

```bash
curl -s -X POST $G/api/auth/register -H "$JSON" -d '{"username":"a","password":"short"}'
```

**400** `VALIDATION_FAILED`, в `fieldErrors` — два элемента с `field` `username` и `password`
(порядок не гарантирован). Текст `message` — стандартное сообщение Bean Validation, всегда на
английском (локаль API зафиксирована): `size must be between 3 and 50` и
`size must be between 8 and 72`.

## 3. Безопасность: 401, 403, закрытые INTERNAL-пути

Без токена — **401** от Gateway, до маршрутизации:

```bash
curl -s -i $G/api/hotels
```

```
HTTP/1.1 401 Unauthorized
WWW-Authenticate: Bearer
X-Trace-Id: 6ae24df6e3a49763c39974f5549ea28d
{"status":401,"error":"UNAUTHORIZED","message":"Authentication required","path":"/api/hotels",…}
```

С испорченным токеном — **401** `UNAUTHORIZED`, `message` `Invalid or expired token`.

USER на методе ADMIN — **403** `FORBIDDEN` (роль проверяет сам Hotel):

```bash
curl -s -X POST $G/api/hotels -H "Authorization: Bearer $TOKEN" -H "$JSON" \
  -d '{"name":"X","address":"Y","city":"Z"}'
```

`{"status":403,"error":"FORBIDDEN","message":"Access denied","path":"/api/hotels",…}`.
Так же **403** — `GET /api/users`, `GET /api/hotels/2/stats` с `$TOKEN`.

Внутренние шаги саги снаружи не существуют — **404** `NOT_FOUND` с любым токеном и при любом
написании пути:

```bash
for p in /api/rooms/1/release /api/rooms/1/release/ /api/rooms/1/RELEASE /api/rooms/1/confirm-availability; do
  curl -s -o /dev/null -w "$p %{http_code}\n" -X POST $G$p -H "Authorization: Bearer $TOKEN" -H "$JSON" -d '{}'
done
```

Все четыре — `404`. Без токена те же пути — `401` (токен проверяется раньше маршрутизации).
Путь с двойным слэшем (`/api/rooms//1/release`) Gateway отклоняет ещё раньше — **400** `BAD_REQUEST`.

Прямой вызов Hotel в обход Gateway токеном пользователя — **403**: шаги саги доступны только
сервисному токену Booking (роль SERVICE):

```bash
curl -s -X POST localhost:8081/api/rooms/1/release -H "Authorization: Bearer $TOKEN" -H "$JSON" \
  -d '{"bookingId":1,"requestId":"1:1"}'
```

`{"status":403,"error":"FORBIDDEN",…}`.

## 4. Отели и номера (ADMIN)

```bash
A="Authorization: Bearer $ADMIN_TOKEN"
curl -s -i -X POST $G/api/hotels -H "$A" -H "$JSON" \
  -d '{"name":"Морской бриз","address":"Приморская ул., 3","city":"Сочи"}'
```

**201**, заголовок `Location` с путём `/api/hotels/100`, тело
`{"id":100,"name":"Морской бриз","address":"Приморская ул., 3","city":"Сочи","createdAt":"…"}`.

```bash
curl -s -X PATCH $G/api/hotels/100 -H "$A" -H "$JSON" -d '{"address":"Приморская ул., 5"}'
```

**200**, изменился только `address`. `{"name":"   "}` — **400** `VALIDATION_FAILED` (строка из пробелов).

```bash
curl -s -i -X POST $G/api/rooms -H "$A" -H "$JSON" \
  -d '{"hotelId":100,"number":"1","capacity":2,"pricePerNight":7000.00}'
```

**201**, `Location` с путём `/api/rooms/100`, тело
`{"id":100,"hotelId":100,"number":"1","capacity":2,"pricePerNight":7000.00,"available":true,"timesBooked":0}`.
Повтор — **409** `ROOM_NUMBER_TAKEN` (`Room number 1 already exists in hotel 100`).

```bash
curl -s -X PATCH $G/api/rooms/100 -H "$A" -H "$JSON" -d '{"pricePerNight":7500.00,"available":false}'
```

**200**, `pricePerNight` 7500.00, `available` false.

Удаление:

```bash
curl -s -o /dev/null -w "%{http_code}\n" -X DELETE $G/api/rooms/100 -H "$A"    # 204
curl -s -o /dev/null -w "%{http_code}\n" -X DELETE $G/api/hotels/100 -H "$A"   # 204
curl -s $G/api/hotels/100 -H "$A"                                              # 404 HOTEL_NOT_FOUND
curl -s -X DELETE $G/api/rooms/1 -H "$A"     # 409 ROOM_HAS_ACTIVE_RESERVATIONS: у номера бронь в будущем
curl -s -X DELETE $G/api/hotels/1 -H "$A"    # 409 HOTEL_HAS_ACTIVE_RESERVATIONS
```

Номер без будущих броней (например, 304, id 12) удаляется — **204**; здесь его не удаляем, чтобы
не изменить цифры статистики в шаге 7.

## 5. Поиск отелей и номеров

```bash
U="Authorization: Bearer $TOKEN"
curl -s -G $G/api/hotels --data-urlencode "city=москва" -H "$U" | jq '[.content[].name]'
```

`["Северная звезда"]` — город сравнивается без учёта регистра. Кириллицу в query передавайте
через `--data-urlencode`: Gateway отвергает незакодированные символы (400).
`--data-urlencode "name=берег"` → `["Невский берег"]` (подстрока).

```bash
curl -s "$G/api/hotels?sort=name,asc&size=2" -H "$U" | jq '{names: [.content[].name], page, size, totalElements, totalPages}'
```

**200**, страница: 2 отеля по алфавиту, `page` 0, `size` 2, `totalElements` 3, `totalPages` 2.

Свободные номера отеля 1 на даты +10…+12:

```bash
curl -s "$G/api/rooms?hotelId=1&startDate=$(D 10)&endDate=$(D 12)" -H "$U" | jq '[.content[] | {id, number, timesBooked}]'
```

`[{"id":2,"number":"102","timesBooked":1},{"id":3,"number":"103","timesBooked":0}]` — номер 101
занят бронью 2 (+10…+13), 104 на ремонте. Без дат (`?hotelId=1`) — 101, 102, 103.

| Запрос `GET /api/rooms…` | Токен | Ожидание |
|---|---|---|
| `?minCapacity=3&sort=pricePerNight,desc` | USER | 203 (4 места, 8000.00), 103 (3, 6000.00), 303 (3, 4900.00) |
| `?hotelId=2&sort=timesBooked,desc` | USER | 201 (3), 202 (1), 203 (0), 204 (0) |
| `?available=false` | ADMIN | `[{"id":4,"number":"104","available":false}]` |
| `?available=false` | USER | **403** `FORBIDDEN` |
| `?startDate=<дата>` без `endDate` | USER | **400** `BAD_REQUEST` `startDate and endDate must be given together` |
| `?sort=foo` | USER | **400** `BAD_REQUEST` `Sorting by 'foo' is not supported, allowed: […]` |

## 6. Рекомендации

Hotel возвращает свободные номера по возрастанию `times_booked`, при равенстве — по id:

```bash
curl -s "$G/api/rooms/recommend?hotelId=1&startDate=$(D 20)&endDate=$(D 22)" -H "$U" | jq '[.[] | {id, number, timesBooked}]'
```

**200** `[{"id":3,"number":"103","timesBooked":0},{"id":2,"number":"102","timesBooked":1},{"id":1,"number":"101","timesBooked":2}]`
— 104 исключён (ремонт). Без `startDate`/`endDate` — **400** `Required parameter startDate is missing`;
несуществующий `hotelId=999` — `[]`.

То же через Booking (ТЗ: «Booking возвращает список номеров по `times_booked`»):

```bash
curl -s "$G/api/bookings/recommendations?hotelId=1&startDate=$(D 20)&endDate=$(D 22)" -H "$U" | jq '[.[] | {id, number, timesBooked}]'
```

**200**, тот же список в том же порядке. Без `startDate`/`endDate` — **400** `BAD_REQUEST`.

## 7. Статистика загрузки (ADMIN)

По умолчанию период — последние 30 дней `[сегодня − 30, сегодня)`:

```bash
curl -s $G/api/hotels/2/stats -H "$A" | jq '{roomsCount, nightsInPeriod, occupiedRoomNights, occupancyRate, rooms: [.rooms[] | {number, timesBooked, occupiedNights}], idleRooms: [.idleRooms[].number]}'
```

```json
{"roomsCount":4,"nightsInPeriod":30,"occupiedRoomNights":5,"occupancyRate":0.0417,
 "rooms":[{"number":"201","timesBooked":3,"occupiedNights":5},{"number":"202","timesBooked":1,"occupiedNights":0},
          {"number":"203","timesBooked":0,"occupiedNights":0},{"number":"204","timesBooked":0,"occupiedNights":0}],
 "idleRooms":["202","203","204"]}
```

Номер 201 занят 5 ночей (брони 4 и 5); 202 простаивает — его бронь 7 в будущем.
Свой период: `?from=$(D -60)&to=$(D 0)`; `to <= from` или период длиннее 366 дней — **400**.

```bash
curl -s $G/api/hotels/stats -H "$A" | jq '{totalOccupancyRate, hotels: [.hotels[] | {hotelName, occupancyRate}], mostBooked: [.mostBooked[].number], leastBooked: [.leastBooked[].number]}'
```

**200**: `totalOccupancyRate` 0.0361, `hotels` — 0.0417, 0.0417, 0.0250;
`mostBooked` `["201","101","102","202","301"]`, `leastBooked` `["103","203","204","302","303"]`
(104 на ремонте в анти-топ не входит).

## 8. Бронь с выбором номера и повтор `requestId`

```bash
RID=$(uuidgen)
BODY="{\"requestId\":\"$RID\",\"roomId\":3,\"startDate\":\"$(D 30)\",\"endDate\":\"$(D 32)\"}"
curl -s -i -X POST $G/api/bookings -H "$U" -H "$JSON" -d "$BODY"
```

**201**, `Location` с путём `/api/bookings/<id>`, тело
`{"id":<id>,"userId":2,"roomId":3,"startDate":"…","endDate":"…","status":"CONFIRMED","requestId":"<RID>",…}`.

```bash
curl -s -i -X POST $G/api/bookings -H "$U" -H "$JSON" -d "$BODY"
curl -s $G/api/rooms/3 -H "$U" | jq .timesBooked
```

Повтор с тем же `requestId` — **200**, та же бронь (тот же `id`), новая не создаётся.
`timesBooked` номера 103 — `1` (был 0, вырос один раз).

## 9. Автоподбор номера

```bash
curl -s -X POST $G/api/bookings -H "$U" -H "$JSON" \
  -d "{\"requestId\":\"$(uuidgen)\",\"autoSelect\":true,\"hotelId\":2,\"startDate\":\"$(D 3)\",\"endDate\":\"$(D 6)\"}" \
  | jq '{id, roomId, status}'
```

**201** `{"id":<id>,"roomId":7,"status":"CONFIRMED"}`: в отеле 2 на эти даты 201 занят (бронь 6),
рекомендации Hotel — 203, 204 (`times_booked` 0), 202 (1); выбран первый — id 7 (номер 203).
В логе Booking — `booking <id> PENDING created room=auto …`, `booking <id> auto-select attempt 1/3 room=7`,
`booking <id> PENDING -> CONFIRMED`.

## 10. Конфликт дат и номер на ремонте

```bash
curl -s -X POST $G/api/bookings -H "$U" -H "$JSON" \
  -d "{\"requestId\":\"$(uuidgen)\",\"roomId\":1,\"startDate\":\"$(D 11)\",\"endDate\":\"$(D 12)\"}"
```

**409** `{"error":"ROOM_ALREADY_BOOKED","message":"Booking <id> cancelled: Room 1 is already booked for …"}`
— номер 101 занят бронью 2 (+10…+13). Бронь осталась в истории со статусом CANCELLED:

```bash
curl -s "$G/api/bookings?status=CANCELLED" -H "$U" | jq '[.content[] | {id, roomId, status}]'
```

С `"roomId":4` (номер 104 на ремонте) — **409** `ROOM_UNAVAILABLE` (`Booking <id> cancelled: Room 4
is not available for booking`). С `"startDate"` в прошлом или `"endDate" <= "startDate"` — **400**
`VALIDATION_FAILED` с `field` `startDate` или `endDate` соответственно.

## 11. «Только свои брони»

```bash
curl -s $G/api/bookings -H "$U" | jq '[.content[].id]'
curl -s $G/api/bookings/1 -H "Authorization: Bearer $USER2_TOKEN"
curl -s $G/api/bookings/1 -H "$A" | jq '{id, userId, status}'
```

user1 видит только свои брони: сначала созданные выше (сортировка по умолчанию `createdAt,desc`),
затем из сидов — 1, 2, 5, 7, 9; user2 на чужую
бронь 1 получает **404** `BOOKING_NOT_FOUND` (`Booking 1 not found`) — существование не
раскрывается; ADMIN видит любую: `{"id":1,"userId":2,"status":"CONFIRMED"}`.

Список постраничный: `page` с нуля, `size` по умолчанию 20, больше 100 не отдаётся (`size=500` → 100).
У user2 в сидах четыре брони — 3, 4, 6, 8:

```bash
curl -s "$G/api/bookings?page=1&size=2&sort=id,asc" -H "Authorization: Bearer $USER2_TOKEN" \
  | jq '{ids: [.content[].id], page, size, totalElements, totalPages}'
```

**200** `{"ids":[6,8],"page":1,"size":2,"totalElements":4,"totalPages":2}` — вторая страница.

## 12. Отмена брони

```bash
curl -s -X DELETE $G/api/bookings/6 -H "Authorization: Bearer $USER2_TOKEN" | jq '{id, status}'
curl -s $G/api/rooms/5 -H "$U" | jq .timesBooked
```

**200** `{"id":6,"status":"CANCELLED"}`; блокировка в Hotel снята — `timesBooked` номера 201: 3 → `2`.
Повторная отмена — **200** без изменений (`timesBooked` остаётся 2). Та же бронь от имени user1
(`-H "$U"`) — **404** `BOOKING_NOT_FOUND`: чужая.

```bash
curl -s -X DELETE $G/api/bookings/1 -H "$U"
```

**409** `BOOKING_ALREADY_STARTED` (`Booking 1 started on <дата> and cannot be cancelled`) — бронь в
прошлом, это история загрузки.

Отмена брони в статусе PENDING — **409** `BOOKING_IN_PROGRESS`. Руками это не воспроизвести:
PENDING живёт десятки миллисекунд, пока идёт вызов Hotel; правило проверяют автотесты Booking.

## 13. Пользователи (ADMIN)

```bash
curl -s $G/api/users -H "$A" | jq '[.content[] | {id, username, role}]'
curl -s -i -X POST $G/api/users -H "$A" -H "$JSON" \
  -d '{"username":"manager","password":"manager12345","role":"ADMIN"}'
curl -s -X DELETE $G/api/users/2 -H "$A"
```

Список — admin, user1, user2 (+ alice после шага 2); создание — **201**, `Location` с путём
`/api/users/<id>`, `{"id":…,"username":"manager","role":"ADMIN",…}` без пароля в ответе; удаление user1 — **409** `USER_HAS_BOOKINGS` (история броней не теряется).

## 14. Трассировка

Каждый ответ Gateway несёт заголовок `X-Trace-Id`; тот же `traceId` стоит в строках логов всех
сервисов, через которые прошёл запрос (шаблон `LEVEL [имя-сервиса,traceId,spanId]`, в Booking —
`LEVEL [booking-service,traceId,spanId,bookingId]`).

```bash
TRACE=$(curl -s -D - -o /dev/null -X POST $G/api/bookings -H "$U" -H "$JSON" \
  -d "{\"requestId\":\"$(uuidgen)\",\"roomId\":10,\"startDate\":\"$(D 40)\",\"endDate\":\"$(D 42)\"}" \
  | grep -i '^x-trace-id' | tr -d '\r' | awk '{print $2}')
echo $TRACE
grep -h "$TRACE" /tmp/hb-logs/*.log
```

Ожидание — строки трёх сервисов с одним `traceId`:

- `gateway` — `Route matched: booking-service` и `POST /api/bookings -> 201`;
- `booking-service` — переходы саги `booking <id> PENDING created room=10 …`,
  `hotel confirm-availability room=10 requestId=<id>:10` и `booking <id> PENDING -> CONFIRMED`;
  в квадратных скобках этих строк четвёртое поле — `bookingId` из MDC
  (`INFO [booking-service,<traceId>,<spanId>,<id>]`). `requestId` клиента тоже лежит в MDC, но
  шаблоном не выводится;
- `hotel-service` — `POST "/api/rooms/10/confirm-availability"`, решение по резервации
  (`confirm room 10 booking <id> request <id>:10: ACTIVE reservation … created, timesBooked 1`) и
  `Completed 200 OK`.

Тот же `traceId` возвращается в поле `traceId` тела любой ошибки (`ErrorDto`).

## 15. Hotel недоступен: 503 и отмена брони

Выполняйте последним: после перезапуска Hotel его база вернётся к сидам.

1. Остановите `hotel-service`: Ctrl+C в его терминале или, если он запущен в фоне, `kill <pid>`
   (pid — `pgrep -f hotel-service-0.0.1-SNAPSHOT.jar`).
2. Создайте бронь:

   ```bash
   curl -s -X POST $G/api/bookings -H "$U" -H "$JSON" \
     -d "{\"requestId\":\"$(uuidgen)\",\"roomId\":11,\"startDate\":\"$(D 50)\",\"endDate\":\"$(D 52)\"}"
   ```

   Примерно через 1,2–1,3 с — **503**
   `{"error":"HOTEL_UNAVAILABLE","message":"Booking <id> cancelled: Hotel service is unavailable"}`:
   3 попытки confirm и затем 3 попытки компенсации release, обе с паузами 200 и 400 мс.
   Причина в логе Booking зависит от того, как давно остановлен Hotel. Около минуты Booking ещё
   помнит его адрес (реестр Eureka клиент обновляет раз в 30 с, список LoadBalancer кэшируется на
   35 с) и получает `Connection refused`; потом — `Load balancer does not contain an instance for
   the service hotel-service`. Клиент в обоих случаях получает тот же 503 `HOTEL_UNAVAILABLE`.
3. Бронь сохранилась со статусом CANCELLED:

   ```bash
   curl -s "$G/api/bookings?status=CANCELLED&sort=id,desc&size=1" -H "$U" | jq '.content[0] | {id, roomId, status}'
   ```

   `{"id":<id>,"roomId":11,"status":"CANCELLED"}`.
4. В логе Booking — WARN на каждый ретрай (`retry hotel: attempt 1 failed …, next in 200 ms`),
   `booking <id> PENDING -> CANCELLED reason=Hotel service is unavailable` и
   `booking <id> release of room=11 failed, reaper will retry`. Повторите шаг 2 с новым
   `requestId`: каждый запрос даёт breaker до 3 сбоев confirm, окно — последние 10 вызовов,
   `minimumNumberOfCalls=5` и порог 50 %, поэтому CircuitBreaker открывается не позже **2-го**
   запроса (`circuit breaker hotel: State transition from CLOSED to OPEN`, оставшаяся попытка —
   `call not permitted`). Если в окне уже были сбои (например, от прошлого прогона этого
   сценария), он откроется и на 1-м. Следующие запросы получают 503
   примерно за 0,6 с: confirm не вызывается, остаются только ретраи release (у компенсации
   breaker нет). Состояние breaker — только с токеном ADMIN (USER — 403):

   ```bash
   curl -s localhost:8082/actuator/circuitbreakers -H "Authorization: Bearer $ADMIN_TOKEN" | jq .circuitBreakers.hotel.state
   ```

   `"OPEN"`; через 10 с — `"HALF_OPEN"`. `curl -s localhost:8082/actuator/health` при этом
   остаётся `{"status":"UP"}`: открытый breaker не делает Booking «нездоровым».
5. Запросы Gateway к самому Hotel (`curl -s $G/api/hotels -H "$U"`) в это время — **503**
   `SERVICE_UNAVAILABLE`.
6. Запустите Hotel снова (для логов в файл — `>> /tmp/hb-logs/hotel.log 2>&1 &`). Reaper Booking
   раз в 30 с повторяет release для отменённых броней с неподтверждённым снятием блокировки
   (`hotel_released = false`); пока Hotel не виден в Eureka, попытки неуспешны. После этого в логе
   Booking для каждой такой брони — `booking <id> CANCELLED with unreleased room=11, reaper retries
   release` и `booking <id> released room=11`, в логе Hotel — `release room 11 booking <id>
   request <id>:11: not found, tombstone … inserted` (база Hotel после перезапуска — снова сиды).

## Автотесты

```bash
mvn clean verify
```

Те же правила (роли, коды ошибок, идемпотентность, конкурентные брони, сага с WireMock,
блок INTERNAL-путей) покрыты тестами модулей; внешние сервисы им не нужны.
