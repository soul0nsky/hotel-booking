# T-010 — Hotel: схема, сиды, CRUD отелей и номеров, фильтры, /recommend: разбор

> Тикет: `work/tasks/T-010-hotel-crud.md` · Исполнитель: облачная сессия Claude Code (по логу — Opus, effort medium), cloud ·
> Коммит в main: `2975373 feat(hotel): add schema, seeds, hotel and room CRUD with filters and recommend` · Дата: 2026-10-28

Ссылки `файл:строка` даны по ветке `origin/feat/hotel-crud` (база `cbcf66d`). Пути сокращены:
`hotel/...` = `hotel-service/src/main/java/ru/mifi/hotelbooking/hotel/...`,
`hotel-test/...` = `hotel-service/src/test/java/ru/mifi/hotelbooking/hotel/...`,
`resources/...` = `hotel-service/src/main/resources/...`.

## Что сделано

| Файл | Что это | Зачем |
|---|---|---|
| `resources/db/migration/V1__schema.sql:1-63` | DDL Flyway: `hotels`, `rooms`, `room_reservations` + индексы, CHECK, `COMMENT ON` | схема по контракту `db-hotel.md`; Hibernate её только сверяет (`ddl-auto: validate`) |
| `resources/db/seed/V100__demo_data.sql:4-37` | 3 отеля, 12 номеров, 9 резерваций, сдвиг identity на 100 | демо-данные для показа и ручных проверок |
| `resources/application.yml:7-36` | H2 с `LOCK_TIMEOUT=1000`, `validate`, `open-in-view: false`, профиль `demo` по умолчанию добавляет сиды, `max-page-size: 100` | сиды только в демо, тесты идут на чистой схеме |
| `hotel/entity/Hotel.java`, `Room.java:17-46`, `RoomReservation.java:23-62` | JPA-сущности; статус резервации — `VARCHAR` через `@JdbcTypeCode` | модель данных |
| `hotel/entity/CreatedAtListener.java:13-25` | `@PrePersist` ставит `createdAt` от бина `Clock` | время подменяется в тестах; DEFAULT в DDL Hibernate не использует |
| `hotel/repository/RoomRepository.java:16-103` | `findLockedById` (`PESSIMISTIC_WRITE`), поиск свободных (`NOT EXISTS`), `recommend` с `order by timesBooked, id` | все запросы к номерам в одном месте |
| `hotel/repository/HotelRepository.java:13-24` | фильтры `city` (точно, без регистра) и `name` (подстрока) | фильтрация списка отелей |
| `hotel/exception/*` | `ErrorDto`, `FieldErrorDto`, `ErrorCode` (код → статус), `DomainException` и наследники, `GlobalExceptionHandler` | единый формат ошибок по `errors.md` |
| `hotel/service/impl/RoomServiceImpl.java:33-159`, `HotelServiceImpl.java` | бизнес-логика: проверки, блокировка перед удалением, разбор нарушения UNIQUE | контроллеры без логики |
| `hotel/service/impl/RequestGuards.java:10-32` | белый список сортировки, пара дат `endDate > startDate` | 400 вместо 500 на неверные параметры |
| `hotel/controller/HotelController.java`, `RoomController.java:39-186` | REST: `POST/GET/GET{id}/PATCH/DELETE` для `/api/hotels` и `/api/rooms`, `GET /api/rooms/recommend`; `@PreAuthorize` на каждом методе | эндпойнты `api-hotel.md` волны 1 |
| `hotel/mapper/RoomMapper.java:13-30`, `HotelMapper.java` | MapStruct: entity ↔ DTO, PATCH игнорирует `null` | маппинг без ручного кода |
| `hotel/dto/PageResponse.java:6-17` | своя обёртка страницы | стабильный JSON вместо сериализации `Page` Spring Data |
| `hotel/config/OpenApiConfig.java:11-35`, `ClockConfig.java` | бин `OpenAPI` со схемой `bearerAuth`; бин `Clock` | кнопка Authorize в Swagger UI; единое «сейчас» |
| `hotel-test/...` (11 файлов, 93 теста) | `@WebMvcTest` контроллеров, unit сервисов (Mockito), `@SpringBootTest` с Flyway на профилях `test` и `demo` | каждое правило п. 5 — позитив и негатив |
| `hotel-service/src/test/resources/application-test.yml:1-9` | своя in-memory БД на каждый контекст (`${random.uuid}`), Eureka off | контексты тестов не видят данных друг друга |

## Зачем

- Требование ТЗ: `session_work.md:82` — «CRUD-операции с отелями, номерами и пользователями.»
- Требование ТЗ: `session_work.md:132-136` — `POST /api/hotels` (ADMIN), `POST /api/rooms` (ADMIN),
  `GET /api/hotels` (USER), `GET /api/rooms/recommend` — «те же свободные номера, отсортированные по возрастанию
  times_booked», `GET /api/rooms` — «список всех свободных номеров (USER) (без специальной сортировки)».
- Требование ТЗ: `session_work.md:91` — «Booking Service возвращает список номеров, отсортированный по возрастанию
  times_booked (при равенстве — по идентификатору).»
- Требование ТЗ: `session_work.md:149-150` — «Таблица hotels: id, name, address.», «Таблица rooms: id, hotel_id,
  number, available, times_booked.»
- Требование ТЗ: `session_work.md:154` — «поле AVAILABLE отражает операционную доступность номера … и не используется
  для проверки занятости по датам».
- Требование ТЗ: `session_work.md:40` — «…самостоятельным Spring Boot приложением с in-memory базой данных (H2).»
- Требование ТЗ: `session_work.md:166` — «Swagger/OpenAPI-документация.»
- Критерии рубрики:
  - №4 «Hotel Service» — уровень 3 («CRUD отелей и номеров работает», 3 балла) и шаг к уровню 5 («Фильтры/сортировки,
    расширенная аналитика», 5 баллов): фильтры и сортировки есть, статистики/аналитики ещё нет (волна 2).
  - №8 «Структура БД» — уровень 2 («Расширенная схема (дополнительные поля, индексы, связи) и её документирование»,
    2 балла): `city`, `capacity`, `price_per_night`, таблица `room_reservations`, индексы, FK, `COMMENT ON`.
  - №9 «Предзаполнение» — уровень 2 («с учётом сценариев тестирования и демонстрации бизнес-логики», 2 балла): у сидов
    есть номер на ремонте, RELEASED-резервация и разные `times_booked`.
  - №12 «Обработка ошибок» — уровень 2 («Прозрачные исключения, единый ErrorDTO, корректные статусы кодов API», 2 балла).
  - №1 «Алгоритм занятости» — уровень 2 («Сортировка доступных номеров по возрастанию times_booked (при равенстве — по
    идентификатору)», 2 балла): `/recommend`.

## Как работает

### Слои и путь запроса

```
GET /api/rooms/recommend?startDate=2026-11-21&endDate=2026-11-23&limit=5   (Bearer USER)
  → цепочка Security (T-004): JWT → ROLE_USER
  → DispatcherServlet → RoomController.recommend (RoomController.java:118-128)
      @PreAuthorize("hasAnyRole('USER','ADMIN','SERVICE')")
      @RequestParam LocalDate (ISO), @Min(1) @Max(50) int limit
  → RoomServiceImpl.recommend (RoomServiceImpl.java:74-91)  @Transactional(readOnly = true)
      даты обязательны, endDate > startDate (RequestGuards.java:24-31)
  → RoomRepository.recommend (RoomRepository.java:79-98) — JPQL
  → RoomMapper.toResponse → List<RoomResponse> → JSON 200
ошибка на любом шаге → исключение → GlobalExceptionHandler → ErrorDto + статус
```

Контроллер только принимает и отдаёт данные, логика в сервисе, SQL в репозитории. Так выглядит трёхслойная
структура, которую требует ТЗ (`session_work.md:64-69`).

### Схема: Flyway владеет, Hibernate сверяет

```yaml
# hotel-service/src/main/resources/application.yml:9-23
  datasource:
    # LOCK_TIMEOUT < read-timeout Booking (2000 мс): ожидание блокировки номера завершится 503 ROOM_BUSY раньше
    url: jdbc:h2:mem:hotel;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=1000
    username: sa
    password:
  jpa:
    hibernate:
      ddl-auto: validate
    open-in-view: false
  flyway:
    locations: classpath:db/migration
  data:
    web:
      pageable:
        max-page-size: 100
```

- `ddl-auto: validate` — Hibernate не создаёт таблицы, а только проверяет, что сущности совпадают со схемой из
  Flyway. Расхождение валит старт приложения, а не вылезает потом в рантайме.
- `open-in-view: false` — сессия JPA закрывается вместе с транзакцией сервиса. Ленивое поле, тронутое в
  контроллере, даст ошибку, а не тихий лишний SQL.
- Профиль `demo` (`application.yml:30-36`) добавляет `classpath:db/seed` в `spring.flyway.locations`, и сиды
  `V100__demo_data.sql` накатываются после схемы `V1`. В профиле `test` сидов нет.
- `RESTART WITH 100` (`V100__demo_data.sql:34-37`): сиды вставлены с явными id, и H2 не сдвигает счётчик identity.
  Без сдвига первый `POST` получил бы id=1 и упал на дубликате ключа.

Одна тонкость с enum: в схеме статус резервации хранится как `VARCHAR(10)` + CHECK, а Hibernate 6 для H2 ждёт
нативный `ENUM`. `validate` бы упал, поэтому стоит `@JdbcTypeCode(SqlTypes.VARCHAR)`
(`hotel/entity/RoomReservation.java:51-55`).

### Свободный номер = `available` и нет ACTIVE-пересечения

Даты брони трактуются как **полуоткрытый интервал** `[startDate, endDate)`: день выезда не занят, в этот день
может заехать следующий гость. Два интервала пересекаются, когда `A.start < B.end и A.end > B.start`:

```java
// hotel/repository/RoomRepository.java:79-92
// порядок фиксирован контрактом: реже бронируемые первыми, id — для детерминизма при равенстве
@Query(
    """
    select r from Room r
    where r.available = true
      and (:hotelId is null or r.hotel.id = :hotelId)
      and (:minCapacity is null or r.capacity >= :minCapacity)
      and not exists (
        select 1 from RoomReservation rr
        where rr.room = r
          and rr.status = ru.mifi.hotelbooking.hotel.entity.ReservationStatus.ACTIVE
          and rr.startDate < :endDate
          and rr.endDate > :startDate)
    order by r.timesBooked asc, r.id asc
    """)
```

```
бронь         [10 ───────── 13)
запрос  [8 ── 10)                        свободен (выезд в день заезда)
                         [13 ── 15)      свободен (заезд в день выезда)
              [9 ─────── 11)             занят
                 [11 ─ 12)               занят (внутри)
```

Ровно эти случаи проверяет параметризованный тест на настоящей схеме
(`hotel-test/integration/RoomSearchIntegrationTest.java:57-81`, `@CsvSource` из шести строк).

`available=false` — «на ремонте», и для таких номеров даты не проверяются вообще
(`RoomServiceImpl.java:129-141`): это реализация примечания ТЗ `session_work.md:154`. Индекс
`idx_rooms_recommend (available, times_booked, id)` (`V1__schema.sql:24`) построен под этот запрос.

### Роли в `@PreAuthorize`, в том числе по параметру запроса

```java
// hotel/controller/RoomController.java:92-106
// выведенные из эксплуатации номера (available=false) видит только ADMIN
@PreAuthorize("hasRole('ADMIN') or (hasRole('USER') and #available)")
@GetMapping
public PageResponse<RoomResponse> findAll(
    @RequestParam(required = false) Long hotelId,
    @RequestParam(required = false) Integer minCapacity,
    @RequestParam(defaultValue = "true") boolean available,
    ...
    @ParameterObject @PageableDefault(size = 20, sort = "id") Pageable pageable) {
```

`#available` — SpEL-ссылка на аргумент метода. USER с `available=false` получит 403 тем же путём, что и любой
отказ по роли, а в контроллере не появляется `if`. Методную безопасность включает `@EnableMethodSecurity` из T-004.
В самой ветке T-010 его в проде нет (граница тикета), а тесты включают его своей `@TestConfiguration`
(`hotel-test/support/WebMvcSecurityTestConfig.java:19-38`).

### DELETE: пессимистическая блокировка против гонки

```java
// hotel/service/impl/RoomServiceImpl.java:114-127
@Override
@Transactional
public void delete(Long id) {
  // блокировка строки номера: параллельный confirm не вставит резервацию между проверкой и
  // удалением
  roomRepository.findLockedById(id).orElseThrow(() -> NotFoundException.room(id));
  if (reservationRepository.existsByRoomIdAndStatusAndEndDateAfter(
      id, ReservationStatus.ACTIVE, LocalDate.now(clock))) {
    log.info("room {} delete rejected: active reservations", id);
    throw ConflictException.roomHasActiveReservations(id);
  }
  roomRepository.deleteRoomById(id);
  log.info("room {} deleted", id);
}
```

Без блокировки возможна гонка «проверил → кто-то вставил резервацию → удалил вместе с ней» (check-then-act).
`@Lock(PESSIMISTIC_WRITE)` (`RoomRepository.java:18-20`) превращается в `SELECT … FOR UPDATE`, и строка номера
заблокирована до конца транзакции. Удаление отеля блокирует все его номера **в порядке id**
(`RoomRepository.java:22-25`). Одинаковый порядок у всех транзакций исключает взаимную блокировку (deadlock).
`LOCK_TIMEOUT=1000` ограничивает ожидание одной секундой.

Та же идея для уникальности номера в отеле: предварительный `existsBy…` даёт понятную ошибку, но гонку двух POST
не закрывает. Последнее слово за `UNIQUE (hotel_id, number)` в БД, а нарушение при `saveAndFlush` переводится в
`409 ROOM_NUMBER_TAKEN` (`RoomServiceImpl.java:143-154`).

### Единый `ErrorDto`

```java
// hotel/exception/ErrorDto.java:7-15
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorDto(
    Instant timestamp,
    int status,
    String error,
    String message,
    String path,
    String traceId,
    List<FieldErrorDto> fieldErrors) {}
```

`GlobalExceptionHandler` (`hotel/exception/GlobalExceptionHandler.java:38-203`) — `@RestControllerAdvice`,
наследник `ResponseEntityExceptionHandler`. Наследование означает, что стандартные исключения Spring MVC
(405, 415, битый JSON, нет параметра, нет пути) обрабатывает базовый класс через `handleExceptionInternal`
(`:106-124`) и они не долетают до общего `@ExceptionHandler(Exception.class)` → 500. Доменные исключения несут
`ErrorCode`, а у кода есть статус (`ErrorCode.java:10-24`), поэтому обработчик не гадает:

| Исключение | Код в `ErrorDto` | Статус |
|---|---|---|
| `@Valid` на теле не прошёл | `VALIDATION_FAILED` + `fieldErrors` | 400 |
| неверные даты, сортировка, битый JSON | `BAD_REQUEST` | 400 |
| `@PreAuthorize` отказал (`:52-58`) | `FORBIDDEN` | 403 |
| нет отеля/номера | `HOTEL_NOT_FOUND` / `ROOM_NOT_FOUND` | 404 |
| номер занят / есть ACTIVE-резервации | `ROOM_NUMBER_TAKEN` / `*_HAS_ACTIVE_RESERVATIONS` | 409 |
| всё прочее | `INTERNAL_ERROR`, без деталей наружу | 500 |

`AuthenticationException` не обрабатывается, а пробрасывается дальше (`:60-64`): 401 формирует
`AuthenticationEntryPoint` цепочки безопасности. Если бы его поймал общий обработчик, клиент получил бы 500.

### Тесты по уровням

| Уровень | Чем | Что доказывает |
|---|---|---|
| web | `@WebMvcTest(RoomController.class)` + `@Import(WebMvcSecurityTestConfig.class)`, `jwt().authorities(ROLE_*)` (`hotel-test/support/Jwts.java:25-27`) | коды, валидация, 403 USER на ADMIN-методах, тело `ErrorDto` |
| сервис | unit + Mockito, настоящие MapStruct-мапперы | ветвления, порядок «блокировка → проверка → удаление» (`InOrder`) |
| БД | `@SpringBootTest` на профиле `test` с Flyway | полуоткрытый интервал, порядок `/recommend`, 409 на занятом |
| сиды | `@SpringBootTest` на профиле `demo` (`DemoSeedIntegrationTest.java:40-92`) | 3/12/9 строк, инвариант `times_booked` = числу ACTIVE, сдвиг identity |

Теория: module_02:831-845 — `spring-boot-starter-data-jpa` (Hibernate, HikariCP, `@Transactional`), драйвер H2
добавляется отдельно (так и сделано: `h2` в scope `runtime`); module_01:3420 — `@Transactional` (на каждом
методе сервиса, `readOnly = true` для чтения); module_01:1357 — MapStruct `@Mapper`/`@Mapping` (`RoomMapper.java:13-29`);
module_04:460-500 — `@ControllerAdvice` + `@ExceptionHandler`, `@Valid` (`GlobalExceptionHandler`, `RoomController.java:67`);
module_04:657-763 — springdoc, бин `OpenAPI`, `@Operation`/`@ApiResponse` (`OpenApiConfig.java:16-34`, на каждом
эндпойнте); module_03:289-334 — пагинация и фильтрация через query-параметры, существительные во множественном
числе (`/api/rooms?hotelId=…&page=…`); module_04:601 — `ResponseEntity.created()` → 201
(`RoomController.java:74`); module_05:539-568 — `@PreAuthorize`.

## Решения агента

| Решение | Альтернативы | Почему так |
|---|---|---|
| Схема — Flyway, `ddl-auto: validate` | `ddl-auto: create`/`update` | схемой владеет миграция (ADR-009); расхождение сущностей и DDL видно на старте |
| Сиды — отдельная location, включается профилем `demo` | `data.sql`; сиды в `V1` | тесты идут на чистой схеме, демо — с данными |
| `flyway-database-h2` не добавлен | добавить по тексту тикета | во Flyway 11.7.2 (из Boot 3.5.16) поддержка H2 в `flyway-core` (коммит `add862d`) |
| springdoc `2.8.17` (`hotel-service/pom.xml`) | 2.6/2.7 | последняя 2.8.x; линия 2.8 собрана под Boot 3.5 |
| Свободен = `NOT EXISTS` по ACTIVE-резервациям с `start < :end AND end > :start` | проверять занятость в Java | один запрос, пагинация в БД, полуоткрытый интервал |
| `available=false` — правилом в `@PreAuthorize` через `#available` | `if` в контроллере | контроллер без логики, отказ тем же путём 403 |
| `findLockedById` (`PESSIMISTIC_WRITE`) перед удалением; номера отеля — в порядке id | оптимистическая блокировка `@Version`; без блокировки | закрывает check-then-act; одинаковый порядок исключает deadlock |
| `LOCK_TIMEOUT=1000` в URL H2 | значение по умолчанию | ожидание блокировки должно кончиться раньше read-timeout Booking (2000 мс) |
| UNIQUE при `saveAndFlush` → `409 ROOM_NUMBER_TAKEN` | только `existsBy…` | предварительная проверка не закрывает гонку двух POST |
| Белый список полей сортировки (`RequestGuards.java:14-22`) | отдать `Pageable` как есть | неизвестное поле дало бы 500 из `PropertyReferenceException` |
| `@PageableDefault(size = 20)` явно | умолчание Spring | у `@PageableDefault` умолчание — 10 |
| `createdAt` от `Clock` через `@PrePersist`-слушателя-бина (`CreatedAtListener.java:13-25`) | DEFAULT в DDL | Hibernate вставляет `NULL` явно, и DEFAULT не срабатывает; время подменяется в тестах |
| Своя in-memory БД на тестовый контекст (`${random.uuid}`) | одно имя `hotel` | H2 с одним именем общая на всю JVM, и контексты видели данные друг друга |
| Security-конфиг только в `src/test` | написать свой `SecurityFilterChain` в прод | прод-конфиг делает параллельный T-004 (граница тикета) |

## Что поймал ревью

Отдельного файла `REVIEW.md` нет: ревью `spec-reviewer` (Opus) шло локально, findings записаны в логе
`work/logs/T-010.md` (2026-10-28 23:35). Подтверждено: DDL совпадает с контрактом байт в байт, сиды = `seeds.md`,
роли/DTO/коды верны, 93 теста. Блокеров нет.

| Finding | Как исправлено |
|---|---|
| Фильтры отелей `city`/`name` и сортировки не проверены на настоящей БД (только web-срезом) | не закрыто, доработка внесена в тикет T-020 |
| Роль `SERVICE` → 403 на прочих эндпойнтах не проверена | → T-020 |
| `/v3/api-docs` закрыт токеном (до T-004 в ветке закрыто всё) | → T-020 (вместе с открытыми путями `security.md`) |
| Косметика: при `available=false` всё равно валидируются даты | → T-020 |
| Косметика: DELETE при `LOCK_TIMEOUT` → 500, а не понятный код | → T-020 |
| Косметика: строка отеля при удалении не блокируется (блокируются только номера) | → T-020 |
| Косметика: заголовок `Location` строится от адреса сервиса, за Gateway он неверный | → T-020 |
| Автор коммитов ветки — `Claude` | закрыто squash-коммитом в `main` (автор — владелец репозитория) |

## Оркестрация в этом тикете

- **Заморозка контракта.** До старта волны оркестратор заморозил контракты v1: `errors.md`, `security.md`,
  `api-hotel.md`, `db-hotel.md`, `seeds.md`. Агент копировал DDL «дословно», и ревью подтвердило совпадение
  байт в байт. Это и позволило T-010 и T-011 идти параллельно, не договариваясь между собой: обе части
  `seeds.md` описывают одни и те же брони (`booking_id` ↔ `request_id "<bookingId>:<roomId>"`).
- **Изоляция по модулям.** Можно менять только `hotel-service/**`; Security, INTERNAL-эндпойнты и статистика
  исключены явно. Поэтому агент сам подложил тестовую `@TestConfiguration` с `@EnableMethodSecurity`, а не
  написал прод-конфиг, который столкнулся бы с T-004.
- **Облачная сессия, ветка от общей базы.** Запуск `claude --cloud` из `hotel-booking/`, база `cbcf66d`, та же
  что у T-004/T-011. Промпт `reports/T-010-prompt.md` включал тикет, шесть контрактов целиком и skills
  `spring-conventions`/`testing-conventions`: облако не видит `work/`. Модель по логу — Opus, effort medium.
- **Сбой первого запуска.** Как у T-004: без Claude GitHub App ветке некуда было пушиться; после установки —
  нейтральное имя `feat/hotel-crud`.
- **Гейт Spotless.** `clean verify` в отдельном worktree на JDK 17 у оркестратора: форматирование проверяется
  на фазе `verify`.
- **Пробное слияние волны.** В `integ/wave1` T-010 встретился с T-004 в `hotel-service/pom.xml`,
  `application.yml` и `HotelServiceApplicationTest`. Конфликты объединены вручную, после слияния — 237 зелёных
  тестов на всю волну.
- **Независимое ревью** — `spec-reviewer` с чистым контекстом против контрактов; findings не блокируют и вынесены
  в T-020, а не правятся в этой ветке.
- **Squash** в `main` — `2975373`.
- **Что было бы лучше.** Агент сам записал в коммите `3a28049`: до слияния с T-004 `@PreAuthorize` в проде не
  применяется, роли включает только тестовая конфигурация. Ревью T-004 и T-011 отметили то же самое для срезов
  `@WebMvcTest`. Стоило заранее заложить в волну один `@SpringBootTest` на настоящей прод-цепочке после слияния —
  он бы доказал роли «по-боевому».

## Проверь себя

1. Почему `existsByHotelIdAndNumber` перед вставкой недостаточно, чтобы номер в отеле был уникален? Что
   закрывает гонку?
2. Номер забронирован на `[10, 13)`. Будет ли он в выдаче `/api/rooms?startDate=+13&endDate=+15`? А на `[+12, +14)`?
   Запишите условие пересечения.
3. Что будет, если убрать `findLockedById` из `RoomServiceImpl.delete`, а параллельно Booking подтвердит
   резервацию этого номера?
4. Что будет, если в `application.yml` поставить `ddl-auto: validate`, а у `RoomReservation.status` убрать
   `@JdbcTypeCode(SqlTypes.VARCHAR)`?
5. (стиль итогового теста) Какая аннотация позволяет обработать исключения всех контроллеров в одном классе?
   - A) `@ExceptionHandler` на методе контроллера
   - B) `@ControllerAdvice` (`@RestControllerAdvice`)
   - C) `@ResponseStatus` на классе исключения
   - D) `@Transactional(rollbackFor = Exception.class)`

<details><summary>Ответы</summary>

1. Между проверкой и вставкой второй запрос может пройти ту же проверку (check-then-act). Гонку закрывает
   `CONSTRAINT uq_rooms_hotel_number UNIQUE (hotel_id, number)` (`V1__schema.sql:19`). Нарушение при `saveAndFlush`
   переводится в 409 `ROOM_NUMBER_TAKEN` (`RoomServiceImpl.java:143-154`).
2. `[+13, +15)` — свободен: условие пересечения `rr.startDate < :endDate AND rr.endDate > :startDate`, а `13 > 13`
   ложно. `[+12, +14)` — занят: `10 < 14` и `13 > 12`.
3. Возможна гонка: удаление проверило «ACTIVE-резерваций нет», Booking вставил резервацию, удаление стёрло номер
   вместе с ней каскадом (`ON DELETE CASCADE`). Бронь в Booking останется `CONFIRMED` на несуществующий номер.
   `PESSIMISTIC_WRITE` заставляет вторую транзакцию ждать (до `LOCK_TIMEOUT=1000`).
4. Приложение не стартует. По комментарию в `RoomReservation.java:51` и коммиту `ccbaa95`, Hibernate 6 для H2
   ожидает у enum-поля нативный тип `ENUM`, а в схеме Flyway `VARCHAR(10)`, и `validate` падает на этом расхождении.
5. B) `@ControllerAdvice` / `@RestControllerAdvice` вместе с методами `@ExceptionHandler` внутри него
   (module_04:460-500). `@ExceptionHandler` прямо в контроллере ловит исключения только этого контроллера.
</details>
