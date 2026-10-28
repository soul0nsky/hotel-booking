# T-011 — Booking: схема, сиды, пользователи (ADMIN), чтение броней: разбор

> Тикет: `work/tasks/T-011-booking-users.md` · Исполнитель: облачная сессия Claude Code (по логу — Opus, effort medium), cloud ·
> Коммит в main: `3440889 feat(booking): add schema, seeds, admin user CRUD and own-bookings read API` · Дата: 2026-10-28

Ссылки `файл:строка` даны по ветке `origin/feat/booking-users` (база `cbcf66d`). Пути сокращены:
`booking/...` = `booking-service/src/main/java/ru/mifi/hotelbooking/booking/...`,
`booking-test/...` = `booking-service/src/test/java/ru/mifi/hotelbooking/booking/...`,
`resources/...` = `booking-service/src/main/resources/...`.

Многое здесь устроено так же, как в Hotel (T-010): Flyway + `validate`, профиль `demo` с сидами, `ErrorDto`,
`PageResponse`, белый список сортировки, `Clock`. Поэтому разбор упирает в то, что для Booking **новое**:
пароли, «только свои брони», текущий пользователь из JWT, условный переход статуса.

## Что сделано

| Файл | Что это | Зачем |
|---|---|---|
| `resources/db/migration/V1__schema.sql:1-40` | `users` и `bookings`: UNIQUE `username`, UNIQUE `(user_id, request_id)`, CHECK статусов и дат, FK на `users`, индексы | схема `db-booking.md`; ключ идемпотентности уже в схеме |
| `resources/db/seed/V100__demo_data.sql:1-22` | 3 пользователя с BCrypt-хэшами, 9 броней (даты через `DATEADD`), сдвиг identity на 100 | демо; брони совпадают с `room_reservations` в Hotel |
| `resources/application.yml:1-36` | H2, `validate`, `open-in-view: false`, профиль `demo`, `max-page-size: 100`, `booking.reaper.enabled: false` | как в Hotel; reaper — волна 2 |
| `booking/entity/User.java`, `Role`, `Booking.java:21-74`, `BookingStatus` | сущности; в `Booking` — `userId` (не `@ManyToOne`), `requestId`, `hotelReleased`, `createdAt/updatedAt` | модель данных |
| `booking/entity/TimestampListener.java:12-26` | `@PrePersist`/`@PreUpdate` от бина `Clock` | время создания и изменения подменяется в тестах |
| `booking/repository/BookingRepository.java:14-38` | `findByUserId…`, `findByIdAndUserId`, `existsByUserId`, условный `transitionStatus` | «только свои»; переходы статуса для саги волны 2 |
| `booking/config/PasswordEncoderConfig.java:8-16` | бин `BCryptPasswordEncoder` (сила 10) | пароли хранятся хэшем |
| `booking/validation/MaxUtf8Bytes.java`, `MaxUtf8BytesValidator.java` | своя аннотация Bean Validation: длина строки в **байтах** UTF-8 | BCrypt не принимает больше 72 байт |
| `booking/security/AuthenticatedUser.java`, `AuthenticatedUserArgumentResolver.java:16-50`, `config/WebConfig.java:10-20` | параметр контроллера `AuthenticatedUser(id, admin)`, заполняется из JWT | одно место, где читается claim `uid` |
| `booking/controller/UserController.java:35-130` | `GET/GET{id}/POST/PATCH/DELETE /api/users`, на классе `@PreAuthorize("hasRole('ADMIN')")` | CRUD пользователей для ADMIN |
| `booking/controller/BookingController.java:27-67` | `GET /api/bookings` (свои, фильтр `status`), `GET /api/bookings/{id}` | история броней пользователя |
| `booking/service/impl/UserServiceImpl.java:23-106`, `BookingQueryServiceImpl.java:20-50` | бизнес-логика: `USERNAME_TAKEN`, `USER_HAS_BOOKINGS`, своя/чужая бронь | контроллеры без логики |
| `booking/exception/*`, `dto/PageResponse.java`, `config/OpenApiConfig.java`, `config/ClockConfig.java:7-15` | `ErrorDto` и обработчик, страница, Swagger с `bearerAuth`, бин `Clock` | общие части по контрактам |
| `booking-test/...` (12 файлов) | `@WebMvcTest`, unit (Mockito), `@DataJpaTest` на настоящей схеме, `@SpringBootTest` на профилях `test` и `demo` | каждое правило п. 6 — позитив и негатив |

## Зачем

- Требование ТЗ: `session_work.md:120-122` — «DELETE /user — удалить пользователя (ADMIN).», «POST /user — создать
  пользователя (ADMIN).», «PATCH /user — обновить данные пользователя (ADMIN).»
- Требование ТЗ: `session_work.md:124` — «GET /bookings — история бронирований пользователя (USER).»
- Требование ТЗ: `session_work.md:127` — «GET /booking/{id} — получить бронирование по id (USER).»
- Требование ТЗ: `session_work.md:78` — «Просмотр своей истории бронирований.»
- Требование ТЗ: `session_work.md:160-161` — «USER — только личные операции.», «ADMIN — операции с отелями, номерами и
  пользователями.»
- Требование ТЗ: `session_work.md:144-145` — «Таблица users: id, username, password, role.», «Таблица bookings: id,
  user_id, room_id, start_date, end_date, status (PENDING/CONFIRMED/CANCELLED), created_at.»
- Требование ТЗ: `session_work.md:104` — идемпотентность по «корреляционному идентификатору (например, requestId)»:
  в схеме уже есть `request_id` и `UNIQUE (user_id, request_id)`, хотя создание брони будет только в волне 2.
- Критерии рубрики:
  - №3 «Booking Service» — уровень 4 («Проверка прав доступа и фильтрация „только свои бронирования“», 4 балла) для
    чтения; пагинация и идемпотентность в схеме — задел на уровень 5 (5 баллов). Создание и отмена брони — волна 2.
  - №6 «Безопасность» — роли на эндпойнтах через `@PreAuthorize` (вклад в уровень 5, 5 баллов, вместе с T-004).
  - №8 «Структура БД» — уровень 2 («Расширенная схема … и её документирование», 2 балла).
  - №9 «Предзаполнение» — уровень 2 (2 балла): у пользователей есть брони в прошлом и будущем и одна отменённая.
  - №12 «Обработка ошибок» — уровень 2 (единый `ErrorDto`, корректные статусы, 2 балла).

## Как работает

### «Только свои»: кто такой текущий пользователь

Контроллеру не нужно знать, как устроен JWT. Он объявляет параметр типа `AuthenticatedUser`:

```java
// booking/controller/BookingController.java:61-66
@GetMapping("/{id}")
public BookingResponse getBooking(AuthenticatedUser currentUser, @PathVariable Long id) {
  return bookingQueryService.findById(id, currentUser);
}
```

Spring MVC перебирает зарегистрированные `HandlerMethodArgumentResolver`-ы. Наш регистрируется в `WebConfig`
(`booking/config/WebConfig.java:16-19`) и заполняет параметр из `SecurityContextHolder`:

```java
// booking/security/AuthenticatedUserArgumentResolver.java:27-43
@Override
public AuthenticatedUser resolveArgument(
    MethodParameter parameter,
    ModelAndViewContainer mavContainer,
    NativeWebRequest webRequest,
    WebDataBinderFactory binderFactory) {
  Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
  if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
    throw new AuthenticationCredentialsNotFoundException("No user token");
  }
  // Аргументы резолвятся до @PreAuthorize, поэтому сервисный токен (валиден, но без uid) должен
  // получить здесь тот же 403, что дала бы проверка роли, а не 401 или 500.
  if (!(jwt.getClaim(UID_CLAIM) instanceof Number uid)) {
    throw new AccessDeniedException("Token does not belong to a user");
  }
  return new AuthenticatedUser(uid.longValue(), isAdmin(authentication));
}
```

Путь запроса:

```
GET /api/bookings/5   Bearer {sub: user2, uid: 3, roles: [USER]}
  → цепочка Security (T-004) → JwtAuthenticationToken в SecurityContextHolder
  → DispatcherServlet → resolveArgument → AuthenticatedUser(3, admin=false)
  → прокси @PreAuthorize("hasAnyRole('USER','ADMIN')") (BookingController.java:31) — ок
  → BookingQueryServiceImpl.findById (:41-49)
       не ADMIN → findByIdAndUserId(5, 3)  → бронь 5 принадлежит user_id=2 → пусто
  → NotFoundException.booking(5) → 404 BOOKING_NOT_FOUND
```

```java
// booking/service/impl/BookingQueryServiceImpl.java:41-49
@Override
@Transactional(readOnly = true)
public BookingResponse findById(Long id, AuthenticatedUser currentUser) {
  Optional<Booking> booking =
      currentUser.admin()
          ? bookingRepository.findById(id)
          : bookingRepository.findByIdAndUserId(id, currentUser.id());
  return booking.map(bookingMapper::toResponse).orElseThrow(() -> NotFoundException.booking(id));
}
```

Почему **404**, а не 403, на чужую бронь: 403 сообщил бы «такая бронь есть, но она не ваша», и перебором id можно
было бы узнать, сколько броней в системе. 404 не отличает «нет» от «чужая». Фильтр по владельцу стоит в самом
SQL-запросе (`findByIdAndUserId`), а не «загрузил и проверил». Забыть такую проверку невозможно, потому что без неё
запрос просто ничего не найдёт.

Список `GET /api/bookings` всегда фильтруется по `currentUser.id()` — даже для ADMIN, по контракту
(`BookingController.java:46-55`, коммит `0625622`).

### Пароли: BCrypt и 72 байта

```java
// booking/service/impl/UserServiceImpl.java:48-59
@Override
@Transactional
public UserResponse create(CreateUserRequest request) {
  if (userRepository.existsByUsername(request.username())) {
    throw ConflictException.usernameTaken(request.username());
  }
  User user = userMapper.toEntity(request);
  user.setPassword(passwordEncoder.encode(request.password()));
  User saved = saveUnique(user);
  log.info("user {} created role={}", saved.getId(), saved.getRole());
  return userMapper.toResponse(saved);
}
```

В БД попадает только хэш (`$2a$10$…`), открытый пароль не хранится и в ответе его нет (`UserResponse` без поля
пароля). Так велит module_05:499-537 (`BCryptPasswordEncoder`) и module_05:94-110 («хэш пароля, не открытый текст»).

У BCrypt есть предел: на вход идёт не больше **72 байт**. `@Size(max = 72)` считает **символы**, а кириллическая
буква в UTF-8 занимает 2 байта: 40 русских букв = 80 байт проходят `@Size`, и тогда `encode` бросает исключение →
500. Поэтому сделана своя аннотация:

```java
// booking/validation/MaxUtf8BytesValidator.java:7-20
public class MaxUtf8BytesValidator implements ConstraintValidator<MaxUtf8Bytes, CharSequence> {

  private int maxBytes;

  @Override
  public void initialize(MaxUtf8Bytes annotation) {
    maxBytes = annotation.value();
  }

  @Override
  public boolean isValid(CharSequence value, ConstraintValidatorContext context) {
    return value == null || value.toString().getBytes(StandardCharsets.UTF_8).length <= maxBytes;
  }
}
```

Сама аннотация (`booking/validation/MaxUtf8Bytes.java:16-29`) — обычная аннотация Java с
`@Retention(RUNTIME)` и `@Target`, плюс `@Constraint(validatedBy = …)`. Это ровно механика из module_01:822-1012
(мета-аннотации) и module_01:871-877 (только `RUNTIME` видна во время выполнения). Применение:
`@NotBlank @Size(min = 8, max = 72) @MaxUtf8Bytes(72) String password` (`dto/CreateUserRequest.java:12`).

В PATCH (`dto/UpdateUserRequest.java:9-16`) `null` означает «не менять», поэтому `@NotBlank` поставить нельзя.
Пароль из одних пробелов отсекает `@Pattern(regexp = "(?s).*\\S.*")`.

### Удаление пользователя с бронями → 409

```java
// booking/service/impl/UserServiceImpl.java:82-92
@Override
@Transactional
public void delete(Long id) {
  User user = getUser(id);
  // Брони — история загрузки отелей (ADR-007): пользователя с ними не удаляем, FK бы не дал.
  if (bookingRepository.existsByUserId(id)) {
    throw ConflictException.userHasBookings(id);
  }
  userRepository.delete(user);
  log.info("user {} deleted", id);
}
```

### Условный переход статуса вместо `@Version`

Тикет просил `@Version`, но в замороженной схеме нет колонки версии, и `validate` упал бы. Агент выбрал «условный
UPDATE» — его контракт `api-booking.md` тоже допускает:

```java
// booking/repository/BookingRepository.java:24-37
/**
 * Условный переход статуса: строка меняется, только если бронь всё ещё в {@code from}. Вместо
 * {@code @Version}: в замороженной схеме нет колонки версии, а сага и reaper волны 2 гонятся
 * именно за статус. Возвращает число изменённых строк (0 — переход проигран).
 */
@Modifying(clearAutomatically = true, flushAutomatically = true)
@Query(
    "update Booking b set b.status = :to, b.updatedAt = :now"
        + " where b.id = :id and b.status = :from")
int transitionStatus(
    @Param("id") Long id,
    @Param("from") BookingStatus from,
    @Param("to") BookingStatus to,
    @Param("now") Instant now);
```

Если сага и reaper одновременно попытаются перевести одну бронь из `PENDING`, `WHERE status = 'PENDING'` пропустит
только первого: второй получит `0` изменённых строк и поймёт, что проиграл. Это та же «оптимистическая» идея, только
вместо номера версии сравнивается сам статус.

### 403 против 401 в обработчике ошибок

```java
// booking/exception/GlobalExceptionHandler.java:73-85
/**
 * {@code @PreAuthorize} отказал аутентифицированному пользователю → 403. Аноним уходит дальше в
 * {@code ExceptionTranslationFilter}: ему положен 401 от entry point, а не 403.
 */
@ExceptionHandler(AccessDeniedException.class)
public ResponseEntity<ErrorDto> handleAccessDenied(
    AccessDeniedException ex, HttpServletRequest request) {
  Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
  if (authentication == null || authentication instanceof AnonymousAuthenticationToken) {
    throw ex;
  }
  return respond(ErrorCode.FORBIDDEN, "Access denied", request.getRequestURI(), null);
}
```

Это аккуратнее, чем в Hotel (T-010, `GlobalExceptionHandler.java:54-58` там всегда отвечает 403). Если анонимный запрос
дойдёт до `@PreAuthorize`, Booking вернёт правильный 401, а не 403.

### Что при ошибке

| Ситуация | Ответ |
|---|---|
| USER вызывает `/api/users/**` | 403 `FORBIDDEN` (`@PreAuthorize` на классе, `UserController.java:37`) |
| валидный токен без `uid` (сервисный) на `/api/bookings` | 403 из резолвера |
| `username` занят (проверка или гонка на UNIQUE) | 409 `USERNAME_TAKEN` (`UserServiceImpl.java:51-53, 98-105`) |
| удаление пользователя с бронями | 409 `USER_HAS_BOOKINGS` |
| чужая или несуществующая бронь | 404 `BOOKING_NOT_FOUND` |
| пароль > 72 байт, пустые поля | 400 `VALIDATION_FAILED` + `fieldErrors` |
| сортировка по `password`/`hotelReleased` | 400 (`SortWhitelist.java:13-20`), без утечки схемы |

### Тесты

- `@WebMvcTest` (`booking-test/controller/UserControllerTest.java`, `BookingControllerTest.java`): токены через
  `jwt().jwt(j -> j.claim("uid", …)).authorities(…)` (`booking-test/support/TestJwt.java:21-25`), роли включает
  `TestSecurityConfig` (`@TestConfiguration` + `@EnableMethodSecurity`, `booking-test/support/TestSecurityConfig.java:12-18`).
- `@DataJpaTest` на настоящей схеме Flyway (`BookingRepositoryTest`): `UNIQUE(user_id, request_id)`, «только свои»,
  условный переход выигран/проигран.
- `@SpringBootTest` профиля `demo` (`booking-test/integration/DemoSeedTest.java:32-58`): сиды грузятся,
  `passwordEncoder.matches("admin12345", admin.getPassword())` — хэш в сидах действительно от пароля из README.

Теория: module_05:499-537 — `PasswordEncoder` и `BCryptPasswordEncoder`; module_05:539-568 — `@PreAuthorize`, в том
числе на классе; module_05:94-110 — хранить хэш, а не пароль; 401 vs 403; module_04:460-500 — `@Valid`, `@Size`,
`@ControllerAdvice`; module_01:822-1012 — своя аннотация и мета-аннотации (`@Target`, `@Retention`); module_04:371-383 —
`@PathVariable`, `@RequestParam`; module_02:831-845 — `JpaRepository` и derived-запросы `findBy…`; module_03:289-334 —
пагинация `?page=&size=`, фильтр `?status=`.

## Решения агента

| Решение | Альтернативы | Почему так |
|---|---|---|
| `HandlerMethodArgumentResolver` для `AuthenticatedUser` | `@AuthenticationPrincipal Jwt` в каждом методе и чтение `uid` там же | claim `uid` читается в одном месте (п. 5 тикета) |
| Токен без `uid` → 403 в резолвере | 401 / NPE → 500 | резолвер работает **до** `@PreAuthorize`; 403 совпадает с тем, что дала бы проверка роли |
| Чужая бронь → 404 | 403 | не раскрывать существование чужих броней |
| Фильтр владельца в запросе (`findByIdAndUserId`) | загрузить по id и сравнить `userId` в Java | проверку нельзя забыть |
| `@MaxUtf8Bytes(72)` | только `@Size(max = 72)` | `@Size` считает символы; 40 кириллических = 80 байт → 500 в BCrypt |
| Условный `UPDATE … WHERE status = :from` | `@Version` (просил тикет) | в замороженной схеме нет колонки версии; контракт допускает оба варианта |
| `Booking.userId` (Long), не `@ManyToOne User` | связь JPA | брони читаются без пользователя, лишний join не нужен |
| UNIQUE при `saveAndFlush` → `USERNAME_TAKEN` | только `existsByUsername` | предварительная проверка не закрывает гонку |
| Белый список сортировки | `Pageable` как есть | 400 вместо 500 и без доступа к `password`/`hotelReleased` |
| `@Pattern(\S)` на пароле в PATCH | `@NotBlank` | `@NotBlank` запретил бы `null` («не менять») |
| `AccessDeniedException` для анонима пробрасывается | всегда 403 | аноним должен получить 401 от entry point |
| Своя H2 на тестовый контекст, `BookingServiceApplicationTest` → профиль `test` | общая БД | профиль `demo` иначе протекал бы сидами в тесты |
| `csrf()` в тестах запросов | — | до T-004 цепочка по умолчанию с включённым CSRF; после T-004 безвредно |

## Что поймал ревью

Отдельного файла `REVIEW.md` нет: ревью `spec-reviewer` (Opus) шло локально, findings записаны в логе
`work/logs/T-011.md` (2026-10-28 23:30). **Блокеров нет.**

| Finding | Как исправлено |
|---|---|
| Нет `@SpringBootTest` без тестового security-конфига: то, что прод-`@EnableMethodSecurity` реально применяет роли, тестами не доказано | не закрыто в ветке; доработка внесена в тикет T-013 |
| `DemoSeedTest` открывает `/v3/api-docs` через `jwt()` (`DemoSeedTest.java:119`) и маскирует то, что docs в проде закрыты токеном | → T-013 |
| Косметика: `@Version` заменён условным `UPDATE … WHERE status` | принято: контракт допускает оба варианта |
| Косметика: `@Modifying` без `@Transactional` на методе репозитория | → T-013 |
| Косметика: `Location` при создании пользователя строится от адреса сервиса, за Gateway он неверный | → T-013 |
| Косметика: сортировка без второго ключа (страницы при равных `createdAt` нестабильны) | → T-013 |
| Косметика: гонка удаления пользователя (бронь создана между проверкой и `delete`) → 500 от FK | → T-013 |
| Семантический конфликт при пробном слиянии: два бина `clock` (`ClockConfig` T-011 и `JwtConfig` T-004) | исправлено в `integ/wave1`: оставлен `ClockConfig` (`systemDefaultZone` по контракту) |

## Оркестрация в этом тикете

- **Заморозка контракта и изоляция.** Контракты v1 (`errors.md`, `security.md`, `api-booking.md`, `db-booking.md`,
  `seeds.md`) заморожены до старта волны. Тикет явно запрещал Security, `JwtService`, `/api/auth/**` и сагу: их делают
  T-004 и следующие тикеты. Поэтому роли агент включал тестовой `@TestConfiguration`, а не прод-конфигом.
- **Облачная сессия, ветка от общей базы.** `claude --cloud` из `hotel-booking/`, база `cbcf66d`, параллельно с
  T-004 и T-010. Промпт `reports/T-011-prompt.md`: тикет + шесть контрактов + skills `spring-conventions` и
  `testing-conventions`. Модель по логу — Opus, effort medium. Первый запуск упёрся в отсутствие Claude GitHub App;
  после установки ветка запушена как `feat/booking-users`.
- **Проверка у оркестратора.** Отдельный worktree, `clean verify` на JDK 17 (вместе с гейтом Spotless), правки только
  в `booking-service/**`.
- **Пробное слияние волны.** T-011 сливался последним, и именно на нём проявился семантический конфликт с T-004:
  каждая ветка по отдельности собиралась, а вместе Spring видел два бина `Clock`. Разрешено в `integ/wave1` в пользу
  контракта. Итог — 237 тестов зелёные.
- **Независимое ревью** — `spec-reviewer` с чистым контекстом; некритичные findings ушли в T-013, а не правились в
  ветке.
- **Squash** в `main` — `3440889`; авторство `Claude` в коммитах ветки снимается squash-ом.
- **Что было бы лучше.** Бин `Clock` нужен и выпуску JWT (T-004), и сущностям (T-011). Если общий бин не закреплён
  за одним тикетом, при параллельной работе его объявят оба. Это стоило записать в контракт или в план волны
  заранее. Ещё стоило сразу требовать один «боевой» `@SpringBootTest` после слияния: он закрыл бы первый finding
  ревью.

## Проверь себя

1. Почему `GET /api/bookings/{id}` для чужой брони возвращает 404, а не 403? Где именно стоит проверка владельца?
2. Что будет, если создать пользователя с паролем из 40 русских букв, а `@MaxUtf8Bytes(72)` убрать?
3. Сага и reaper одновременно вызывают `transitionStatus(5, PENDING, CANCELLED, now)` и
   `transitionStatus(5, PENDING, CONFIRMED, now)`. Что вернёт каждый вызов и какой статус останется?
4. Что получит запрос с валидным сервисным токеном (роль `SERVICE`, без `uid`) на `GET /api/bookings`? Почему
   ответ даёт резолвер, а не `@PreAuthorize`?
5. (стиль итогового теста) Как правильно хранить пароли пользователей в Spring Security?
   - A) В открытом виде в отдельной таблице с ограниченным доступом
   - B) В виде хэша через `PasswordEncoder`, например `BCryptPasswordEncoder`
   - C) Зашифрованными симметричным ключом из `application.yml`
   - D) В Base64, чтобы их нельзя было прочитать напрямую

<details><summary>Ответы</summary>

1. Ответ 403 подтвердил бы, что бронь с таким id существует. 404 не отличает «нет» от «чужая». Проверка стоит в
   самом запросе: `findByIdAndUserId(id, currentUser.id())` (`BookingQueryServiceImpl.java:44-47`). Для не-ADMIN
   чужая бронь просто не находится.
2. `@Size(max = 72)` пропустит пароль: символов 40, а байт в UTF-8 — 80. `BCryptPasswordEncoder.encode` бросит
   исключение (больше 72 байт), общий обработчик превратит его в 500 вместо 400 `VALIDATION_FAILED`.
3. Первый выполненный `UPDATE … WHERE id = 5 AND status = 'PENDING'` вернёт `1` и сменит статус. Второй вернёт `0`:
   статус уже не `PENDING`. Останется статус того, кто успел первым, а проигравший узнаёт об этом по `0`.
4. 403. Аргументы метода контроллера резолвятся **до** вызова прокси `@PreAuthorize`. Резолвер не находит числовой
   claim `uid` и бросает `AccessDeniedException` (`AuthenticatedUserArgumentResolver.java:37-41`), а обработчик для
   аутентифицированного пользователя отдаёт 403.
5. B) Хэш через `PasswordEncoder` / `BCryptPasswordEncoder` (module_05:499-537, module_05:94-110). Base64 — не защита,
   а кодировка, обратимая без ключа.
</details>
