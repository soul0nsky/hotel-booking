# Hotel Booking — микросервисная система бронирования отелей

Учебный проект: управление отелями и номерами, регистрация и вход пользователей, бронирование
номеров с двухшаговым согласованием (сага Booking → Hotel), рекомендации номеров по равномерности
загрузки и статистика загрузки. Четыре Spring-приложения: реестр сервисов Eureka, API Gateway и два
бизнес-сервиса со своими базами данных.

## Содержание

- [Архитектура](#архитектура)
- [Стек и версии](#стек-и-версии)
- [Требования](#требования)
- [Сборка и запуск](#сборка-и-запуск)
- [Демо-учётки и данные](#демо-учётки-и-данные)
- [Эндпойнты](#эндпойнты)
- [Swagger UI](#swagger-ui)
- [Как протестировать](#как-протестировать)
- [Документация](#документация)
- [Известные ограничения](#известные-ограничения)

## Архитектура

```mermaid
flowchart LR
    client([Клиент: curl / Swagger UI])

    subgraph infra[Инфраструктура]
        gw["API Gateway :8080<br/>проверка JWT, маршрутизация,<br/>блок INTERNAL-путей, X-Trace-Id"]
        eureka["Eureka Server :8761<br/>реестр сервисов"]
    end

    subgraph booking[Booking Service :8082]
        bsvc["auth, users, bookings<br/>выпуск JWT RS256, сага"]
        bdb[("H2 booking<br/>users, bookings")]
    end

    subgraph hotel[Hotel Management Service :8081]
        hsvc["hotels, rooms, stats<br/>confirm-availability / release"]
        hdb[("H2 hotel<br/>hotels, rooms,<br/>room_reservations")]
    end

    client -->|"HTTP + Bearer JWT"| gw
    gw -->|"lb://booking-service<br/>/api/auth, /api/users, /api/bookings"| bsvc
    gw -->|"lb://hotel-service<br/>/api/hotels, /api/rooms"| hsvc
    bsvc -->|"OpenFeign + Resilience4J<br/>сервисный JWT (роль SERVICE)"| hsvc
    bsvc --- bdb
    hsvc --- hdb
    gw -.->|"регистрация и поиск инстансов"| eureka
    bsvc -.-> eureka
    hsvc -.-> eureka
    bsvc -.->|"JWT пользователя (RS256):<br/>выдаётся при входе/регистрации"| client
```

- **Gateway** — единая точка входа. Проверяет подпись и срок JWT до маршрутизации (нет/плохой
  токен → 401), находит инстансы сервисов через Eureka (`lb://`), закрывает внутренние шаги саги
  `/api/rooms/{id}/confirm-availability` и `/release` (снаружи → 404), ставит заголовок `X-Trace-Id`
  на каждый ответ, агрегирует Swagger UI обоих сервисов. Роли не проверяет — это делают сервисы.
- **Booking Service** — пользователи, вход и регистрация, выпуск JWT (RS256, приватный ключ есть
  только у него), бронирования. Бронь проходит сагу: PENDING → вызов Hotel `confirm-availability`
  → CONFIRMED или CANCELLED с компенсацией `release` ([docs/saga.md](docs/saga.md)).
- **Hotel Management Service** — отели, номера, поиск свободных номеров по датам, рекомендации
  (`times_booked ASC, id ASC`), статистика загрузки, временные блокировки номеров на даты
  (`room_reservations`).
- **Защита в глубину**: каждый сервис сам проверяет JWT публичным ключом (OAuth2 Resource Server)
  и роли: URL-правила задают зону роли (`SERVICE` — только шаги саги и `/api/rooms/recommend`,
  `USER`/`ADMIN` — остальной `/api/**`), `@PreAuthorize` на методе — точное правило, путь вне зон
  закрыт. Прямой вызов на порт сервиса без токена тоже получает 401.
- У каждого сервиса своя in-memory база H2; схема — Flyway ([docs/database.md](docs/database.md)).

## Стек и версии

| Компонент | Версия |
|---|---|
| Java (target) | 17 (собирается и на JDK 21) |
| Spring Boot | 3.5.16 (`spring-boot-starter-parent`) |
| Spring Cloud | 2025.0.3 (BOM): Netflix Eureka, Gateway (server-webflux) 4.3.5, OpenFeign 4.3.3, CircuitBreaker + Resilience4J 2.2.0, LoadBalancer |
| Безопасность | Spring Security OAuth2 Resource Server, Nimbus JOSE (JWT RS256), BCrypt |
| Данные | Spring Data JPA (Hibernate), H2 (in-memory), Flyway |
| Маппинг и код | MapStruct 1.6.3, Lombok (версия из Boot BOM), Bean Validation |
| Наблюдаемость | Spring Boot Actuator, Micrometer Tracing (Brave), `feign-micrometer` |
| Документация API | springdoc-openapi 2.8.17 (webmvc-ui в сервисах, webflux-ui в Gateway) |
| Тесты | JUnit 5, Mockito, Spring Boot Test, Spring Security Test, WireMock 3.13.2 |
| Форматирование | Spotless 3.10.4 + google-java-format 1.28.0 (`spotless:check` в фазе `verify`) |

Обоснование выбора версий — [ADR-006](docs/adr/ADR-006-build-stack.md).

## Требования

- **JDK 17 или новее** (`java -version`). Проверено на JDK 17 и 21.
- **Maven 3.9+** (`mvn -v`). Внешние библиотеки отдельно ставить не нужно: Maven скачивает все
  зависимости из Maven Central при первой сборке (нужен доступ в интернет; дальше — из `~/.m2`).
- Для сценариев из `docs/scenarios.md`: `curl`, `jq` 1.6+,
  `uuidgen` (или `cat /proc/sys/kernel/random/uuid` в Linux).
- Свободные порты 8761, 8080, 8081, 8082.

## Сборка и запуск

### Сборка и тесты

```bash
mvn clean verify                 # компиляция, все тесты, проверка форматирования (Spotless)
mvn clean package -DskipTests    # только собрать jar-файлы
mvn spotless:apply               # отформатировать код, если verify упал на spotless:check
```

Результат — исполняемые jar в `<модуль>/target/<модуль>-0.0.1-SNAPSHOT.jar`.

### Запуск

Порядок: **Eureka → Hotel → Booking → Gateway** (каждый в своём терминале). Сервисы стартуют и
без Eureka, но регистрируются только после её запуска.

```bash
java -jar eureka-server/target/eureka-server-0.0.1-SNAPSHOT.jar
java -jar hotel-service/target/hotel-service-0.0.1-SNAPSHOT.jar
java -jar booking-service/target/booking-service-0.0.1-SNAPSHOT.jar
java -jar gateway/target/gateway-0.0.1-SNAPSHOT.jar
```

Или без сборки jar, из корня репозитория:

```bash
mvn -pl eureka-server spring-boot:run
mvn -pl hotel-service spring-boot:run
mvn -pl booking-service spring-boot:run
mvn -pl gateway spring-boot:run
```

Готовность:

- `http://localhost:8761` — панель Eureka: зарегистрированы `GATEWAY`, `HOTEL-SERVICE`, `BOOKING-SERVICE`;
- `curl localhost:8080/actuator/health` → `{"status":"UP"}`.

После старта Gateway подхватывает реестр Eureka не сразу (кэш клиента, до ~30–60 с). Пока
инстанс не виден, Gateway отвечает `503 SERVICE_UNAVAILABLE` — подождите и повторите запрос.

Чтобы видеть логи всех сервисов в файлах (нужно для сценария трассировки), запускайте так:

```bash
mkdir -p /tmp/hb-logs
java -jar hotel-service/target/hotel-service-0.0.1-SNAPSHOT.jar > /tmp/hb-logs/hotel.log 2>&1 &
# аналогично для остальных модулей
```

### Профиль `demo` и демо-данные

В Hotel, Booking и Gateway `spring.profiles.default=demo`. В Hotel и Booking без явного профиля
Flyway кроме схемы (`db/migration/V1__schema.sql`) применяет демо-данные
(`db/seed/V100__demo_data.sql`); в Hotel и Gateway профиль `demo` ещё включает DEBUG-строку на
каждый запрос (`DispatcherServlet` и `Route matched`) — по ней виден traceId. Базы
in-memory — при каждом перезапуске сервиса данные создаются заново. Даты броней в сидах
отсчитываются от дня запуска, поэтому Hotel и Booking нужно запускать в один день.

Запуск без демо-данных — любой другой активный профиль, например
`java -jar hotel-service/target/hotel-service-0.0.1-SNAPSHOT.jar --spring.profiles.active=empty`
(в Booking тогда не будет и администратора). Тесты работают в профиле `test` без сидов.

## Демо-учётки и данные

| Логин | Пароль | Роль | id |
|---|---|---|---|
| `admin` | `admin12345` | ADMIN | 1 |
| `user1` | `user12345` | USER | 2 |
| `user2` | `user12345` | USER | 3 |

Отели: 1 «Северная звезда» (Москва), 2 «Невский берег» (Санкт-Петербург), 3 «Волжская волна»
(Казань); по 4 номера в каждом (id 1–12, номера 101–104, 201–204, 301–304). Номер 104 (id 4) на
ремонте (`available = false`). Девять броней в прошлом и будущем, в том числе одна отменённая;
полная таблица — [docs/database.md](docs/database.md#демо-данные-профиль-demo).
Новые записи получают id начиная со 100.

## Эндпойнты

Все пути — через Gateway `http://localhost:8080`; сервисы принимают те же пути на своих портах.
Роли: **U** — USER, **A** — ADMIN, **S** — SERVICE (сервисный токен Booking). Тело ошибок —
единый `ErrorDto` (`timestamp, status, error, message, path, traceId, fieldErrors`), где
`error` — машинный код (`ROOM_ALREADY_BOOKED`, `VALIDATION_FAILED`, …). Списки — `PageResponse`
(`content, page, size, totalElements, totalPages`); параметры `page` (с 0), `size` (по умолчанию 20,
максимум 100), `sort=поле,asc|desc`.

### Booking Service (порт 8082)

| Метод и путь | Роли | Что делает | Успех |
|---|---|---|---|
| `POST /api/auth/register` | аноним | регистрация с ролью USER, сразу выдаёт токен | 201 `AuthResponse` |
| `POST /api/auth/login` | аноним | вход: `accessToken`, `tokenType = Bearer`, `expiresIn = 3600` | 200 `AuthResponse` |
| `GET /api/users` | A | список пользователей; `sort` ∈ `id`, `username`, `createdAt` | 200 страница |
| `GET /api/users/{id}` | A | пользователь | 200 |
| `POST /api/users` | A | создать пользователя с ролью USER или ADMIN | 201 + `Location` |
| `PATCH /api/users/{id}` | A | изменить логин, пароль, роль (`null` — не менять) | 200 |
| `DELETE /api/users/{id}` | A | удалить; есть брони → 409 `USER_HAS_BOOKINGS` | 204 |
| `POST /api/bookings` | U, A | создать бронь: номер вручную (`roomId`) или автоподбор (`autoSelect: true`); ключ идемпотентности `requestId` | 201 новая, 200 повтор `requestId` |
| `GET /api/bookings` | U, A | **свои** брони (и для ADMIN); фильтр `status`; `sort` ∈ `createdAt`, `startDate`, `id` (по умолчанию `createdAt,desc`) | 200 страница |
| `GET /api/bookings/{id}` | U, A | своя бронь; ADMIN — любая; чужая → 404 | 200 |
| `DELETE /api/bookings/{id}` | U, A | отмена будущей CONFIRMED-брони (снимает блокировку в Hotel) | 200 `BookingResponse` (CANCELLED) |
| `GET /api/bookings/recommendations` | U, A | номера по возрастанию `times_booked` (прокси Hotel `/api/rooms/recommend`, те же параметры) | 200 список |

### Hotel Management Service (порт 8081)

| Метод и путь | Роли | Что делает | Успех |
|---|---|---|---|
| `POST /api/hotels` | A | создать отель (`name`, `address`, `city`) | 201 + `Location` |
| `GET /api/hotels` | U, A | список; `city` (точно, без учёта регистра), `name` (подстрока); `sort` ∈ `id`, `name`, `city`, `createdAt` | 200 страница |
| `GET /api/hotels/{id}` | U, A | отель | 200 |
| `PATCH /api/hotels/{id}` | A | частичное изменение | 200 |
| `DELETE /api/hotels/{id}` | A | удалить с номерами; есть текущие или будущие брони → 409 `HOTEL_HAS_ACTIVE_RESERVATIONS` | 204 |
| `GET /api/hotels/{id}/stats` | A | загрузка отеля за `[from, to)` (по умолчанию последние 30 дней), простаивающие номера | 200 |
| `GET /api/hotels/stats` | A | сводка по всем отелям, топ-5 и анти-топ-5 номеров | 200 |
| `POST /api/rooms` | A | создать номер (`hotelId`, `number`, `capacity` 1–10, `pricePerNight`, `available`) | 201 + `Location` |
| `GET /api/rooms` | U, A | свободные номера: `hotelId`, `minCapacity`, `startDate` + `endDate`, `available` (`false` — только ADMIN); `sort` ∈ `id`, `number`, `pricePerNight`, `capacity`, `timesBooked` | 200 страница |
| `GET /api/rooms/recommend` | U, A, S | рекомендации: `startDate`, `endDate` (обязательны), `hotelId`, `minCapacity`, `limit` 1–50; порядок `timesBooked ASC, id ASC` | 200 список |
| `GET /api/rooms/{id}` | U, A | номер | 200 |
| `PATCH /api/rooms/{id}` | A | частичное изменение (`hotelId`, `timesBooked` не меняются) | 200 |
| `DELETE /api/rooms/{id}` | A | удалить; есть текущие или будущие брони → 409 `ROOM_HAS_ACTIVE_RESERVATIONS` | 204 |
| `POST /api/rooms/{id}/confirm-availability` | **S** | шаг саги: блокировка номера на даты. **Через Gateway — 404** | 200 |
| `POST /api/rooms/{id}/release` | **S** | шаг саги: снятие блокировки (компенсация). **Через Gateway — 404** | 200 |

### Служебные пути

Без токена:

| Путь | Где |
|---|---|
| `/actuator/health`, `/actuator/info` | Gateway, Hotel, Booking |
| `/swagger-ui.html`, `/v3/api-docs` | Gateway (агрегатор), Hotel, Booking |

Только ADMIN (USER — 403, без токена — 401): `/actuator/circuitbreakers`, `/actuator/retries` на
Booking :8082 — состояние CircuitBreaker и Retry вызовов Hotel, например
`curl -s localhost:8082/actuator/circuitbreakers -H "Authorization: Bearer $ADMIN_TOKEN"`.

### Соответствие путям из ТЗ

Пути приведены к REST и одинаковы на Gateway и в сервисах ([ADR-001](docs/adr/ADR-001-rest-paths.md)).

| В ТЗ | В проекте |
|---|---|
| `POST /user/register` | `POST /api/auth/register` (аноним) |
| `POST /user/auth` | `POST /api/auth/login` (аноним) |
| `POST /user`, `PATCH /user`, `DELETE /user` | `POST /api/users`, `PATCH /api/users/{id}`, `DELETE /api/users/{id}` (+ `GET /api/users`, `GET /api/users/{id}`) |
| `POST /booking` | `POST /api/bookings` |
| `GET /bookings` | `GET /api/bookings` (только свои, с пагинацией) |
| `GET /booking/{id}`, `DELETE /booking/{id}` | `GET /api/bookings/{id}`, `DELETE /api/bookings/{id}` |
| «Booking возвращает номера по `times_booked`» | `GET /api/bookings/recommendations` |
| `POST /api/hotels`, `GET /api/hotels` | без изменений (+ `GET/PATCH/DELETE /api/hotels/{id}`, фильтры, пагинация) |
| `POST /api/rooms`, `GET /api/rooms` | без изменений (+ `GET/PATCH/DELETE /api/rooms/{id}`, фильтр по датам `startDate`/`endDate`) |
| `GET /api/rooms/recommend` | без изменений, `startDate`/`endDate` обязательны |
| статистика | `GET /api/hotels/{id}/stats`, `GET /api/hotels/stats` |
| `confirm-availability`, `release` | без изменений, только роль SERVICE, снаружи закрыты |

Отклонение от ТЗ: поиск и рекомендации номеров принимают даты `startDate`/`endDate` — свободен
номер с `available = true` без пересекающейся брони на эти даты ([ADR-004](docs/adr/ADR-004-reservations-saga.md)).

## Swagger UI

`http://localhost:8080/swagger-ui.html` (перенаправляет на `/swagger-ui/index.html`) — одна страница
документации на Gateway:

1. В выпадающем списке **Select a definition** справа вверху выберите `hotel-service` или
   `booking-service`.
2. Получите токен: `POST /api/auth/login` в `booking-service` (или curl из
   [docs/scenarios.md](docs/scenarios.md)) и скопируйте `accessToken`.
3. Нажмите **Authorize**, вставьте токен **без** префикса `Bearer` (схема `bearerAuth` добавит его
   сама) → Authorize. Токен действует час.

У каждого сервиса есть и собственный Swagger UI: `http://localhost:8081/swagger-ui.html`,
`http://localhost:8082/swagger-ui.html`.

## Как протестировать

- **Автотесты**: `mvn clean verify` — unit, web-слой (`@WebMvcTest`), интеграционные на H2,
  WireMock для вызовов Hotel, `WebTestClient` для Gateway. Внешние сервисы и Eureka тестам не нужны.
  Один модуль: `mvn -pl hotel-service verify`. Полная сборка с тестами — около полутора минут. Часть
  тестов идёт на реальном времени: ретраи с паузами и тайм-ауты вызовов Hotel проверяются через
  WireMock с настоящими задержками (самый долгий класс — около 15 с), конкурентные и нагрузочные
  тесты ждут результата до 30 с (обычно укладываются в секунду).
- **Руками**: пошаговые сценарии с curl через Gateway и ожидаемыми ответами —
  [docs/scenarios.md](docs/scenarios.md): вход, роли и 401/403, CRUD, поиск, рекомендации,
  статистика, бронь и идемпотентность, автоподбор, конфликт дат, отмена, сбой Hotel, трассировка.
- **Сквозной прогон стенда**: [scripts/e2e.sh](scripts/e2e.sh) `<каталог логов>` — те же сценарии
  через Gateway одной командой (вход, 401/403/404, бронь и повтор `requestId`, автоподбор, 409,
  10 параллельных броней одного номера → ровно одна 201, отмена, статистика, `traceId` в логах
  Booking и Hotel). Каждый шаг печатает `PASS`/`FAIL`; как поднять стенд с логами в файлы — в
  шапке скрипта.

## Документация

| Документ | О чём |
|---|---|
| [docs/scenarios.md](docs/scenarios.md) | пользовательские сценарии с curl и ожидаемыми ответами |
| [docs/saga.md](docs/saga.md) | сага бронирования: диаграммы, исходы, идемпотентность, блокировки, Retry/Timeout/CircuitBreaker |
| [docs/database.md](docs/database.md) | схемы обеих БД, ER-диаграммы, ограничения и индексы, Flyway, демо-данные |
| [docs/adr/](docs/adr/README.md) | архитектурные решения ADR-001…009 |
| [eureka-server/README.md](eureka-server/README.md) | реестр сервисов |
| [gateway/README.md](gateway/README.md) | API Gateway |
| [hotel-service/README.md](hotel-service/README.md) | Hotel Management Service |
| [booking-service/README.md](booking-service/README.md) | Booking Service |

## Известные ограничения

- **Dev-ключ RSA в репозитории.** `booking-service/src/main/resources/keys/dev-private.pem` подписывает
  все токены и лежит в открытом виде — только для локального учебного стенда. Для реального
  развёртывания ключевую пару нужно сгенерировать заново и передавать приватный ключ секретом
  (переменная окружения, Vault), публичный — во все сервисы ([ADR-002](docs/adr/ADR-002-jwt-rsa.md)).
  Утечка этого ключа — полный доступ: им можно выпустить токен с любой ролью, включая ADMIN и
  сервисную SERVICE ([ADR-003](docs/adr/ADR-003-service-token.md)).
- **Права из токена действуют до его истечения.** Роли все сервисы берут из claim `roles`, поэтому
  после смены роли (`PATCH /api/users/{id}`) старый токен до истечения (не больше часа) работает с
  прежней ролью. Токен удалённого пользователя Booking отклоняет сразу — на каждом запросе
  проверяет, что пользователь из `uid` есть в базе (один запрос по первичному ключу), а Gateway и
  Hotel пользователей не знают и пропускают такой токен до истечения. Для реальной системы — короткий
  токен доступа с обновлением или список отозванных токенов.
- **H2 in-memory.** Данные живут, пока работает процесс: перезапуск сервиса возвращает его базу к
  сидам, и базы Hotel и Booking могут разойтись (например, после перезапуска только Hotel брони в
  Booking ссылаются на резервации, которых в Hotel уже нет). Для чистого состояния перезапускайте
  оба сервиса.
- **Spring Cloud 2025.0.x — end of life.** Линия совместима с Boot 3.5 (требование ТЗ), но патчей
  безопасности больше не получает ([ADR-006](docs/adr/ADR-006-build-stack.md)).
- **Регистрация раскрывает занятость логина**: `409 USERNAME_TAKEN` — принятый компромисс ради
  понятной ошибки; вход при этом не различает «нет логина» и «неверный пароль» (одинаковый 401).
- **Сервисы доступны в обход Gateway** на своих портах. Это не дыра: каждый сервис сам проверяет
  JWT и роли, а INTERNAL-эндпойнты Hotel требуют сервисного токена, который выпускает только Booking.
- **Зависший слот при двойном сбое.** Если компенсация `release` не прошла даже после ретраев, её
  добирает фоновая задача (reaper). Если же процесс Booking упал раньше, чем reaper успел — слот в
  Hotel остаётся занятым (`ACTIVE`); в лог пишется WARN с `bookingId`, снять можно повторным
  `release` с тем же ключом попытки `<bookingId>:<roomId>` ([ADR-004](docs/adr/ADR-004-reservations-saga.md)).
- **Eureka без аутентификации.** Реестр на порту 8761 открыт: кто угодно в той же сети может
  зарегистрировать инстанс под именем сервиса, и Gateway с Booking начнут слать ему запросы.
  Для локального стенда это принято; для реального развёртывания — аутентификация на Eureka
  (Basic или mTLS) либо реестр платформы, например Kubernetes.
- **H2-консоли нет.** Данные смотрятся через API (Swagger UI). Для SQL запустите сервис с файловой
  базой, например Hotel:
  `java -jar hotel-service/target/hotel-service-0.0.1-SNAPSHOT.jar --spring.datasource.url="jdbc:h2:file:/tmp/hb-hotel;AUTO_SERVER=TRUE;LOCK_TIMEOUT=1000"`,
  и подключитесь к той же базе из другого процесса:
  `java -cp ~/.m2/repository/com/h2database/h2/2.3.232/h2-2.3.232.jar org.h2.tools.Shell -url "jdbc:h2:file:/tmp/hb-hotel;AUTO_SERVER=TRUE"`.
  Перед повторным запуском удалите файлы `/tmp/hb-hotel*`: Flyway применит схему и сиды заново.
- **Zipkin не входит в поставку**: трассы видны по `traceId` в логах, визуализация — опционально
  ([ADR-008](docs/adr/ADR-008-tracing-logging.md)).
