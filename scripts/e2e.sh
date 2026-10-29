#!/usr/bin/env bash
# функции готовности вызываются косвенно, через wait_until
# shellcheck disable=SC2317
# Сквозная проверка живого стенда через Gateway: сценарии docs/scenarios.md, каждый шаг
# печатает PASS/FAIL, код выхода ≠ 0 при любом FAIL. Нужны bash 3.2+, curl, jq 1.6+.
#
# Запуск стенда (из корня репозитория, профиль по умолчанию demo — с демо-данными):
#
#   mvn -q clean package -DskipTests
#   mkdir -p /tmp/hb-logs
#   java -jar eureka-server/target/eureka-server-0.0.1-SNAPSHOT.jar   > /tmp/hb-logs/eureka.log  2>&1 &
#   java -jar hotel-service/target/hotel-service-0.0.1-SNAPSHOT.jar   > /tmp/hb-logs/hotel.log   2>&1 &
#   java -jar booking-service/target/booking-service-0.0.1-SNAPSHOT.jar > /tmp/hb-logs/booking.log 2>&1 &
#   java -jar gateway/target/gateway-0.0.1-SNAPSHOT.jar               > /tmp/hb-logs/gateway.log 2>&1 &
#   scripts/e2e.sh /tmp/hb-logs
#
# Остановить стенд: pkill -f 'java -jar .*-0.0.1-SNAPSHOT.jar' (или kill $(jobs -p) из того же shell).
#
# Параметры:
#   $1 / LOG_DIR       каталог логов; ожидаются booking.log и hotel.log (по умолчанию /tmp/hb-logs)
#   GATEWAY            адрес Gateway (http://localhost:8080)
#   EUREKA             адрес Eureka (http://localhost:8761)
#   HOTEL, BOOKING     адреса сервисов для проверки готовности (http://localhost:8081, :8082)
#   WAIT_SECONDS       сколько ждать готовности стенда (180)
#
# Скрипт можно повторять на том же стенде: даты броней сдвинуты на случайное число дней вперёд,
# requestId — новые UUID. Сиды он не портит: бронирует номера на даты, где сидов нет.

set -uo pipefail

LOG_DIR=${1:-${LOG_DIR:-/tmp/hb-logs}}
GATEWAY=${GATEWAY:-http://localhost:8080}
EUREKA=${EUREKA:-http://localhost:8761}
HOTEL=${HOTEL:-http://localhost:8081}
BOOKING=${BOOKING:-http://localhost:8082}
WAIT_SECONDS=${WAIT_SECONDS:-180}

JSON='Content-Type: application/json'
FAILS=0
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

pass() { printf 'PASS  %s\n' "$1"; }
fail() {
  printf 'FAIL  %s — %s\n' "$1" "$2"
  FAILS=$((FAILS + 1))
}

# check <шаг> <ожидание> <факт>
check() {
  if [[ "$3" == "$2" ]]; then pass "$1"; else fail "$1" "ожидалось '$2', получено '$3'"; fi
}

for tool in curl jq; do
  command -v "$tool" >/dev/null || { echo "нет $tool" >&2; exit 2; }
done
# дата через N дней в местном поясе; через jq, а не date: у GNU и BSD date разные ключи сдвига
day() { jq -nr --argjson n "$1" 'now + $n * 86400 | strflocaltime("%Y-%m-%d")'; }

uuid() {
  if [[ -r /proc/sys/kernel/random/uuid ]]; then cat /proc/sys/kernel/random/uuid; else
    uuidgen | tr '[:upper:]' '[:lower:]'
  fi
}

# request <метод> <путь> [токен] [тело] — тело ответа в $TMP/body, заголовки в $TMP/headers,
# статус — в stdout
request() {
  local method=$1 path=$2 token=${3:-} body=${4:-}
  local args=(-s -o "$TMP/body" -D "$TMP/headers" -w '%{http_code}' -X "$method")
  [[ -n "$token" ]] && args+=(-H "Authorization: Bearer $token")
  [[ -n "$body" ]] && args+=(-H "$JSON" -d "$body")
  curl "${args[@]}" "$GATEWAY$path"
}

body() { jq -r "$1" "$TMP/body" 2>/dev/null; }
trace_id() { tr -d '\r' <"$TMP/headers" | awk 'tolower($1) == "x-trace-id:" { print $2 }'; }

# ---------------------------------------------------------------------------------------------
echo "== Готовность стенда (до ${WAIT_SECONDS} с)"

wait_until() {
  local name=$1 deadline=$((SECONDS + WAIT_SECONDS))
  shift
  until "$@"; do
    if ((SECONDS >= deadline)); then
      fail "$name" "не дождались за ${WAIT_SECONDS} с"
      return 1
    fi
    sleep 2
  done
  pass "$name"
}

health_up() {
  [[ "$(curl -s "$1/actuator/health" | jq -r .status 2>/dev/null)" == "UP" ]]
}

eureka_sees_three() {
  local apps
  apps=$(curl -s -H 'Accept: application/json' "$EUREKA/eureka/apps" |
    jq -r '[.applications.application[]? | select(any(.instance[]; .status == "UP")) | .name]
           | sort | join(",")' 2>/dev/null)
  [[ "$apps" == "BOOKING-SERVICE,GATEWAY,HOTEL-SERVICE" ]]
}

# Gateway берёт реестр из Eureka с задержкой: пока его нет, маршруты отвечают 503
gateway_routes() {
  local token
  [[ "$(curl -s -o /dev/null -w '%{http_code}' "$GATEWAY/api/hotels")" == "401" ]] &&
    token=$(login user1 user12345) && [[ -n "$token" ]] &&
    [[ "$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $token" \
      "$GATEWAY/api/hotels")" == "200" ]]
}

# Booking видит Hotel не сразу: свой реестр из Eureka (раз в 30 с) и кэш LoadBalancer (35 с). До
# того вызовы Hotel получают «нет инстанса», и сбои ретраев остаются в окне breaker hotel. Одного
# CLOSED мало: с такими сбоями в окне breaker откроется на первых же вызовах сценариев, даже успешных.
# Готово, когда прокси рекомендаций отвечает 200, breaker CLOSED и в его окне нет сбоев: успешные пробы
# вытесняют их из окна, а если breaker успел открыться, закрывают его из HALF_OPEN.
# Actuator circuitbreakers Booking открыт только ADMIN.
booking_sees_hotel() {
  local token
  token=$(login admin admin12345)
  [[ -n "$token" ]] &&
    [[ "$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $token" \
      "$GATEWAY/api/bookings/recommendations?startDate=$(day 1)&endDate=$(day 2)")" == "200" ]] &&
    [[ "$(curl -s -H "Authorization: Bearer $token" "$BOOKING/actuator/circuitbreakers" |
      jq -r '.circuitBreakers.hotel | "\(.state) \(.failedCalls)"' 2>/dev/null)" == "CLOSED 0" ]]
}

login() {
  curl -s -X POST -H "$JSON" -d "{\"username\":\"$1\",\"password\":\"$2\"}" \
    "$GATEWAY/api/auth/login" | jq -r '.accessToken // empty'
}

wait_until "eureka-server UP" health_up "$EUREKA" || exit 1
wait_until "hotel-service UP" health_up "$HOTEL" || exit 1
wait_until "booking-service UP" health_up "$BOOKING" || exit 1
wait_until "gateway UP" health_up "$GATEWAY" || exit 1
wait_until "Eureka видит gateway, hotel-service, booking-service" eureka_sees_three || exit 1
wait_until "Gateway маршрутизирует в оба сервиса" gateway_routes || exit 1
wait_until "Booking видит Hotel, breaker hotel CLOSED без сбоев в окне" booking_sees_hotel || exit 1

# ---------------------------------------------------------------------------------------------
echo "== Вход (scenarios §1)"

status=$(request POST /api/auth/login "" '{"username":"admin","password":"admin12345"}')
ADMIN_TOKEN=$(body '.accessToken // empty')
check "вход ADMIN → 200" "200" "$status"
check "токен ADMIN выдан, Bearer, 3600 с" "Bearer 3600 true" \
  "$(body '.tokenType') $(body '.expiresIn') $([[ -n "$ADMIN_TOKEN" ]] && echo true)"

status=$(request POST /api/auth/login "" '{"username":"user1","password":"user12345"}')
USER_TOKEN=$(body '.accessToken // empty')
check "вход USER (user1) → 200" "200" "$status"

# ---------------------------------------------------------------------------------------------
echo "== Безопасность (scenarios §3)"

status=$(request GET /api/hotels)
check "без токена → 401 UNAUTHORIZED" "401 UNAUTHORIZED" "$status $(body .error)"
if [[ -n "$(trace_id)" ]]; then pass "401 несёт X-Trace-Id"; else fail "401 несёт X-Trace-Id" "заголовка нет"; fi

status=$(request POST /api/hotels "$USER_TOKEN" '{"name":"X","address":"Y","city":"Z"}')
check "USER на ADMIN-методе POST /api/hotels → 403 FORBIDDEN" "403 FORBIDDEN" "$status $(body .error)"

status=$(request POST /api/rooms/1/release "$USER_TOKEN" '{"bookingId":1,"requestId":"1:1"}')
check "INTERNAL-путь /api/rooms/1/release через Gateway → 404 NOT_FOUND" "404 NOT_FOUND" \
  "$status $(body .error)"

status=$(request POST /api/rooms/1/CONFIRM-AVAILABILITY "$USER_TOKEN" '{}')
check "INTERNAL-путь в другом регистре → 404 NOT_FOUND" "404 NOT_FOUND" "$status $(body .error)"

# ---------------------------------------------------------------------------------------------
# Сиды заняты в пределах ±20 дней; случайный сдвиг — чтобы повторный прогон не упёрся в свои же брони
BASE=$((100 + RANDOM % 800))
START=$(day "$BASE")
END=$(day $((BASE + 2)))

echo "== Бронь и идемпотентность (scenarios §8), даты $START..$END"

RID=$(uuid)
BOOKING_BODY="{\"requestId\":\"$RID\",\"roomId\":3,\"startDate\":\"$START\",\"endDate\":\"$END\"}"
status=$(request POST /api/bookings "$USER_TOKEN" "$BOOKING_BODY")
BOOKING_ID=$(body '.id // empty')
BOOKING_TRACE=$(trace_id)
check "бронь номера 3 → 201 CONFIRMED" "201 CONFIRMED" "$status $(body .status)"
LOCATION=$(tr -d '\r' <"$TMP/headers" | awk 'tolower($1) == "location:" { print $2 }')
if [[ -n "$BOOKING_ID" && "$LOCATION" == */api/bookings/"$BOOKING_ID" ]]; then
  pass "201 несёт Location $LOCATION"
else
  fail "Location брони" "получено '$LOCATION'"
fi

status=$(request POST /api/bookings "$USER_TOKEN" "$BOOKING_BODY")
check "повтор того же requestId → 200, тот же id" "200 $BOOKING_ID" "$status $(body .id)"

# ---------------------------------------------------------------------------------------------
echo "== Автоподбор (scenarios §9)"

status=$(request POST /api/bookings "$USER_TOKEN" \
  "{\"requestId\":\"$(uuid)\",\"autoSelect\":true,\"hotelId\":3,\"startDate\":\"$START\",\"endDate\":\"$END\"}")
check "автоподбор в отеле 3 → 201 CONFIRMED, номер выбран" "201 CONFIRMED true" \
  "$status $(body .status) $(body '.roomId != null')"

# ---------------------------------------------------------------------------------------------
echo "== Конфликт дат (scenarios §10)"

status=$(request POST /api/bookings "$USER_TOKEN" \
  "{\"requestId\":\"$(uuid)\",\"roomId\":3,\"startDate\":\"$(day $((BASE + 1)))\",\"endDate\":\"$(day $((BASE + 3)))\"}")
check "пересечение с бронью номера 3 → 409 ROOM_ALREADY_BOOKED" "409 ROOM_ALREADY_BOOKED" \
  "$status $(body .error)"

# ---------------------------------------------------------------------------------------------
echo "== 10 параллельных броней одного номера на одни даты"

P_START=$(day $((BASE + 10)))
P_END=$(day $((BASE + 12)))
for _ in $(seq 10); do uuid; done |
  xargs -P 10 -I{} curl -s -o /dev/null -w '%{http_code}\n' -X POST \
    -H "Authorization: Bearer $USER_TOKEN" -H "$JSON" \
    -d "{\"requestId\":\"{}\",\"roomId\":10,\"startDate\":\"$P_START\",\"endDate\":\"$P_END\"}" \
    "$GATEWAY/api/bookings" >"$TMP/parallel"
created=$(grep -c '^201$' "$TMP/parallel")
conflicts=$(grep -c '^409$' "$TMP/parallel")
echo "      коды: $(sort "$TMP/parallel" | uniq -c | awk '{printf "%s×%s ", $2, $1}')"
check "ровно одна 201, остальные 9 — 409" "1 9" "$created $conflicts"

# ---------------------------------------------------------------------------------------------
echo "== Отмена будущей брони (scenarios §12)"

status=$(request DELETE "/api/bookings/$BOOKING_ID" "$USER_TOKEN")
check "отмена брони $BOOKING_ID → 200 CANCELLED" "200 CANCELLED" "$status $(body .status)"

# ---------------------------------------------------------------------------------------------
echo "== Статистика (scenarios §7)"

status=$(request GET /api/hotels/stats "$ADMIN_TOKEN")
check "ADMIN GET /api/hotels/stats → 200, 3 отеля" "200 3" "$status $(body '.hotels | length')"

# ---------------------------------------------------------------------------------------------
echo "== Трассировка (scenarios §14), логи в $LOG_DIR"

if [[ "$BOOKING_TRACE" =~ ^[0-9a-f]{32}$ ]]; then
  pass "ответ брони несёт X-Trace-Id $BOOKING_TRACE"
else
  fail "ответ брони несёт X-Trace-Id" "получено '$BOOKING_TRACE'"
fi

# строка лога пишется после ответа клиенту — даём сервису до 10 с
in_log() {
  local file=$1 pattern=$2 deadline=$((SECONDS + 10))
  until grep -q -- "$pattern" "$file" 2>/dev/null; do
    ((SECONDS >= deadline)) && return 1
    sleep 1
  done
}

for service in booking hotel; do
  log="$LOG_DIR/$service.log"
  if [[ ! -r "$log" ]]; then
    fail "traceId в логе $service" "нет файла $log"
  elif [[ -n "$BOOKING_TRACE" ]] && in_log "$log" "$BOOKING_TRACE"; then
    pass "traceId $BOOKING_TRACE в логе $service ($(grep -c -- "$BOOKING_TRACE" "$log") строк)"
  else
    fail "traceId в логе $service" "в $log нет '$BOOKING_TRACE'"
  fi
done

if [[ -n "$BOOKING_TRACE" ]] &&
  grep -- "$BOOKING_TRACE" "$LOG_DIR/booking.log" 2>/dev/null | grep -q "booking $BOOKING_ID PENDING -> CONFIRMED"; then
  pass "переход саги booking $BOOKING_ID PENDING -> CONFIRMED записан с этим traceId"
else
  fail "переход саги в логе booking" "нет строки 'booking $BOOKING_ID PENDING -> CONFIRMED' с traceId"
fi

# ---------------------------------------------------------------------------------------------
echo
if ((FAILS == 0)); then
  echo "ИТОГ: все шаги PASS"
  exit 0
fi
echo "ИТОГ: FAIL — $FAILS шаг(ов)"
exit 1
