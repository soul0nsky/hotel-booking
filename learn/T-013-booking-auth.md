# T-013 — Booking: настоящие регистрация и вход вместо спайк-заглушки: разбор

> Тикет: `work/tasks/T-013-booking-auth.md` · Исполнитель: облачная сессия Claude Code (opus), cloud ·
> Коммит в main: ещё не в `main`; ветка `feat/booking-auth` @ `fbc7f81` слита в `feat/wave2` коммитом
> `67dfbe0 merge feat/booking-auth` (+ правка теста `7e634c4`) · Дата: 2026-10-28

Ссылки даны по коду ветки `origin/feat/booking-auth`. Префикс
`booking-service/src/main/java/ru/mifi/hotelbooking/booking/` сокращён до `booking/…`. Выпуск RS256-токена
(`JwtService`) сделан раньше, в T-004; здесь он только используется.

## Что сделано

| Файл | Что это | Зачем |
|---|---|---|
| `booking/service/AuthService.java`, `booking/service/impl/AuthServiceImpl.java:22-76` | интерфейс и реализация `register`/`login` | бизнес-логика входа вне контроллера (критерий 10) |
| `booking/controller/AuthController.java:23-62` | `POST /api/auth/register` (201) и `POST /api/auth/login` (200) с OpenAPI-аннотациями | эндпойнты по контракту `api-booking.md` |
| `booking/dto/RegisterRequest.java:8-10`, `LoginRequest.java:6`, `AuthResponse.java:4-11` | DTO запроса и ответа (`accessToken`, `tokenType="Bearer"`, `expiresIn`) | валидация на входе, формат ответа из `security.md` |
| `booking/exception/UnauthorizedException.java:3-15` | `INVALID_CREDENTIALS` с одним сообщением | неизвестный логин и неверный пароль неотличимы |
| `booking/security/SecurityErrorHandler.java:23-69` | `AuthenticationEntryPoint` + `AccessDeniedHandler` → `ErrorDto` | 401/403 из фильтров в едином формате |
| `booking/security/AuthenticatedUserArgumentResolver.java:43-54` | проверка «пользователь из `uid` существует» | токен удалённого пользователя → 401 |
| `booking/config/SecurityConfig.java:38-68` | открыты ровно `POST register/login` и пути документации/health | агрегатор Swagger на Gateway забирает `/v3/api-docs` без токена |
| `booking-service/src/main/resources/application.yml:3` | `server.forward-headers-strategy: framework` | `Location` за Gateway указывает на адрес Gateway |
| удалены `booking/service/SpikeAuthService.java`, `dto/TokenResponse.java`, `controller/SpikeController.java` | спайк-логин с захардкоженными пользователями | заглушка заменена настоящим кодом |
| `booking-service/src/test/java/…/integration/AuthApiIntegrationTest.java` | 7 тестов `@SpringBootTest` + MockMvc с настоящими токенами | claims, 409, одинаковые 401, удалённый пользователь, сквозной путь |
| `…/config/SecurityConfigTest.java` | 8 тестов на боевой цепочке без `TestSecurityConfig` | доказывает, что `@EnableMethodSecurity` прод-конфига работает |
| `…/service/impl/AuthServiceImplTest.java`, `…/controller/AuthControllerTest.java`, `…/integration/DemoSeedTest.java` | unit, web-срез, демо-сиды | dummy `matches`, валидация 72 байт, `admin` → `uid=1` |

## Зачем

- Требование ТЗ: `session_work.md:75` — «Регистрация и вход (JWT)».
- Требование ТЗ: `session_work.md:125-126` — «POST /user/register — зарегистрировать пользователя, сгенерировав токен
  (USER)», «POST /user/auth — авторизовать пользователя, сгенерировав токен (USER)». В проекте пути
  `/api/auth/register` и `/api/auth/login` (контракт `api-booking.md`).
- Требование ТЗ: `session_work.md:158` — «JWT-аутентификация (срок действия токена — один час)» → `exp = iat + 3600`.
- Требование ТЗ: `session_work.md:162` — «Каждый сервис проверяет JWT самостоятельно (Resource Server)…».
- Критерий рубрики: №6 — уровень 5 (5 баллов) «Методная безопасность (@PreAuthorize), корректные статусы ошибок
  (401/403), проверка ролей». Здесь закрыты 401/403 в `ErrorDto` и доказано, что `@PreAuthorize` прод-конфига работает.
- Критерий рубрики: №3 — уровень 4 «Проверка прав доступа и фильтрация „только свои бронирования“»: работает
  на настоящих пользователях из БД.
- Критерий рубрики: №12 — уровень 2 «единый ErrorDTO, корректные статусы».

## Как работает

### Вход: одинаковый ответ и одинаковое время

`booking/service/impl/AuthServiceImpl.java:59-70`:

```java
@Override
@Transactional(readOnly = true)
public AuthResponse login(LoginRequest request) {
  Optional<User> user = userRepository.findByUsername(request.username());
  String hash = user.map(User::getPassword).orElse(dummyHash);
  boolean matches = passwordEncoder.matches(request.password(), hash);
  if (user.isEmpty() || !matches) {
    throw UnauthorizedException.invalidCredentials();
  }
  User found = user.get();
  return issueToken(found.getUsername(), found.getId(), found.getRole());
}
```

Две защиты от перебора логинов:

1. **Одинаковый ответ.** И «нет такого логина», и «неверный пароль» дают одно исключение с текстом
   `"Invalid username or password"` (`UnauthorizedException.java:12-14`) → 401 `INVALID_CREDENTIALS`.
2. **Одинаковое время.** BCrypt медленный (~80 мс). Если при неизвестном логине сразу вернуть 401, ответ придёт
   мгновенно, и по времени станет видно, какие логины существуют. Поэтому `matches` выполняется всегда:
   для неизвестного логина — с `dummyHash`, который создаётся в конструкторе тем же encoder
   (`AuthServiceImpl.java:31-46`). Ревьюер замерил: ≈ 88 мс против ≈ 86 мс.

`LoginRequest` без ограничений формата (`LoginRequest.java:5-6`): неверный логин должен давать 401, а не 400
с подсказкой «логин такого вида не бывает».

### Регистрация: переиспользование, а не копия

`booking/service/impl/AuthServiceImpl.java:49-57`:

```java
@Override
public AuthResponse register(RegisterRequest request) {
  UserResponse created =
      userService.create(
          new CreateUserRequest(request.username(), request.password(), Role.USER));
  log.info("user {} registered", created.id());
  return issueToken(created.username(), created.id(), created.role());
}
```

`UserService.create` уже умеет всё нужное (он из ADMIN-API волны 1): проверку логина, хэширование BCrypt,
обработку гонки на UNIQUE `username` (`saveAndFlush` → `DataIntegrityViolationException` → 409 `USERNAME_TAKEN`).
Регистрация отличается только жёстко заданной ролью USER: клиент не может зарегистрировать себя админом.
Пароль ограничен `@MaxUtf8Bytes(72)` (`RegisterRequest.java:10`): BCrypt учитывает только первые 72 байта,
длинный пароль молча обрезался бы.

Claims токена ставит `JwtService.issue(username, userId, roles)` из T-004: `sub` = username, `uid` = id из БД,
`roles` = `[role]`, `iss`, `exp = iat + 3600`. Тест декодирует токен и сверяет `uid` с id сохранённой строки.

### 401/403 из фильтров — почему не `@RestControllerAdvice`

Путь запроса в сервлетном Booking:

```
запрос → DelegatingFilterProxy → FilterChainProxy
          ├─ BearerTokenAuthenticationFilter: токен битый ───────▶ entry point (oauth2ResourceServer) → 401
          ├─ AuthorizationFilter: anyRequest().authenticated()
          │     аноним ──▶ ExceptionTranslationFilter ──────────▶ entry point (exceptionHandling) → 401
          ▼
        DispatcherServlet → резолвер аргументов → @PreAuthorize → контроллер
                              │                     └─ нет роли → AccessDeniedException
                              │                          → GlobalExceptionHandler.handleAccessDenied → 403
                              └─ uid удалён → UsernameNotFoundException
                                   → GlobalExceptionHandler перебрасывает → ExceptionTranslationFilter → 401
```

`@RestControllerAdvice` видит только то, что произошло внутри `DispatcherServlet`. Ошибки фильтров до него не
доходят, поэтому нужен свой `SecurityErrorHandler` (`booking/security/SecurityErrorHandler.java:33-51`):

```java
@Override
public void commence(
    HttpServletRequest request,
    HttpServletResponse response,
    AuthenticationException authException)
    throws IOException {
  response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
  write(request, response, ErrorCode.UNAUTHORIZED, "Authentication required");
}

@Override
public void handle(
    HttpServletRequest request,
    HttpServletResponse response,
    AccessDeniedException accessDeniedException)
    throws IOException {
  write(request, response, ErrorCode.FORBIDDEN, "Access denied");
}
```

Его подключают в двух местах (`booking/config/SecurityConfig.java:60-66`): в `exceptionHandling` (нет токена)
и в `oauth2ResourceServer` (токен битый, просрочен, чужой `iss`). Та же схема, что у Gateway в T-012, только
сервлетная.

### Токен удалённого пользователя

Токен живёт час, а ADMIN может удалить пользователя раньше. Подпись токена при этом остаётся верной.
Проверка стоит в резолвере аргумента `AuthenticatedUser` (`booking/security/AuthenticatedUserArgumentResolver.java:43-54`):

```java
// Аргументы резолвятся до @PreAuthorize, поэтому сервисный токен (валиден, но без uid) должен
// получить здесь тот же 403, что дала бы проверка роли, а не 401 или 500.
if (!(jwt.getClaim(UID_CLAIM) instanceof Number uid)) {
  throw new AccessDeniedException("Token does not belong to a user");
}
// Токен живёт час, а пользователя могут удалить раньше: такой токен — 401 (контракт, C9), и
// проверка здесь одна на все эндпойнты, которым нужен текущий пользователь.
// AuthenticationException уходит из MVC в ExceptionTranslationFilter → entry point.
if (!userRepository.existsById(uid.longValue())) {
  throw new UsernameNotFoundException("User from token no longer exists");
}
```

Чтобы исключение дошло до entry point, `GlobalExceptionHandler` не глотает `AuthenticationException`, а
перебрасывает его (`booking/exception/GlobalExceptionHandler.java:87-91`). Иначе его поймал бы общий
обработчик `Exception.class` и вернул 500.

Ограничение (finding F2): проверка работает только там, где у метода контроллера есть параметр
`AuthenticatedUser`. На `/api/users` (ADMIN) такого параметра нет, и токен удалённого админа там ещё до часа даёт 200.

### Открытые пути и «Location за Gateway»

`booking/config/SecurityConfig.java:43-59`: без токена открыты `POST /api/auth/register` и `/api/auth/login`
(раньше было шире: `/api/auth/**`), `/v3/api-docs/**`, `/swagger-ui/**`, `/swagger-ui.html`,
`/actuator/health/**`, `/actuator/info`. `dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()` нужен затем,
чтобы ответ 400/403 при внутреннем переходе на `/error` не превращался в 401.

`server.forward-headers-strategy: framework` регистрирует `ForwardedHeaderFilter`. Booking строит
`Location: http://<X-Forwarded-Host>:<X-Forwarded-Port>/api/users/1` (проверено зондом ревью). Чтобы это
заработало через настоящий Gateway, Gateway должен эти заголовки слать (см. F1 в разборе T-012).

### Тест на прод-конфиге

`SecurityConfigTest` не импортирует `TestSecurityConfig`. Настоящий USER-токен получен через `/register`,
запрос к ADMIN-методу возвращает 403 `ErrorDto`. Тест с тестовой конфигурацией доказал бы только, что
работает тестовая конфигурация. Здесь проверено, что `@EnableMethodSecurity` стоит в прод-`SecurityConfig`.
В тестах с настоящими токенами часы системные: `JwtTimestampValidator` сверяет `exp` с текущим временем, и
токен, выпущенный по фиксированным часам «в прошлом», был бы уже просрочен.

### Связь с курсом

- `module_05:94-110`: аутентификация — «кто вы», авторизация — «что вам разрешено»; пароль хранится хэшем;
  **401** = не аутентифицирован, **403** = прав не хватает.
- `module_05:116-126`: `AuthenticationManager`, `PasswordEncoder`, `GrantedAuthority` (`ROLE_USER`), `SecurityContextHolder`.
  В коде: `JwtGrantedAuthoritiesConverter` с префиксом `ROLE_` (`SecurityConfig.java:83-90`) превращает
  `roles=["USER"]` в `ROLE_USER`, чтобы работал `hasRole('USER')`.
- `module_05:337-363, :365-380`: цепочка `DelegatingFilterProxy → FilterChainProxy → фильтры → DispatcherServlet`,
  `ExceptionTranslationFilter` и `AuthorizationFilter`. На этом построена схема выше.
- `module_05:389-436`: современная конфигурация — `@Bean SecurityFilterChain`, `authorizeHttpRequests`,
  `requestMatchers`; порядок правил важен.
- `module_05:499-537`: `BCryptPasswordEncoder`, `encoder.encode(...)`.
- `module_05:539-568`: `@EnableMethodSecurity` + `@PreAuthorize("hasRole('ADMIN')")`.
- `module_05:1302, :1310-1316`: Resource Server с JWT сам проверяет подпись и claims; Booking — одновременно
  выпускающий и проверяющий.
- `module_03:240-266`: 201 «ресурс создан» у `register`, 401, 403, 409.

## Решения агента

| Решение | Альтернативы | Почему так |
|---|---|---|
| `register` делегирует `UserService.create` с ролью USER | свой код создания | DRY: проверка логина, BCrypt и гонка UNIQUE → 409 уже написаны и протестированы |
| dummy `matches` при неизвестном логине | ранний `return 401` | время ответа не выдаёт, существует ли логин |
| Один `SecurityErrorHandler` для 401 и 403, подключён в двух местах | два класса; только `exceptionHandling` | битый токен обрабатывает entry point Resource Server, а не `exceptionHandling` |
| Проверка «uid удалён» в резолвере | в `jwtAuthenticationConverter`; на каждом методе | тикет требовал «в одном месте (резолвер)»; цена — пробел F2 |
| `UsernameNotFoundException` для «токен устарел» | своё `AuthenticationException` | работает, потому что это `AuthenticationException`, но имя не по смыслу (F8) |
| Сузить аноним `POST /api/auth/**` до двух путей | оставить шаблон | меньше открытой поверхности; `/api/auth/refresh` без токена → 401 |
| 201 без `Location` у `register` | `Location: /api/users/{id}` | пользователю `/api/users/{id}` закрыт, ссылка вела бы в 403 (исключение в README контрактов) |
| Удалить `SpikeController` целиком | оставить `ping` | Gateway использует `/api/bookings/ping` только как строку маршрута; оказалось, что T-005 этот файл расширял (конфликт) |

## Что поймал ревью

Ревью: облачная сессия, opus medium, `review/booking-auth` @ `436ebf8`. Итог: «сливать после правок», блокеров нет.

| Finding | Как исправлено |
|---|---|
| F1 (портит) — тест «одинаковые 401» сравнивает тела без `timestamp`, но с `traceId`; после слияния с T-005 у каждого ответа свой `traceId`, тест падает | закрыто в `feat/wave2` коммитом `7e634c4`: `body.remove("traceId")` |
| F2 (портит, безопасность) — проверка удалённого пользователя только в резолвере: ADMIN-токен с несуществующим `uid` на `GET /api/users` → 200 (окно ≤ 1 ч) | по логу — «правка при слиянии»; в `feat/wave2` резолвер и `SecurityConfig` не менялись: **не закрыто**. Варианты из ревью: проверка в `jwtAuthenticationConverter` или уточнение контракта |
| F3 — 401 `INVALID_CREDENTIALS` на login без `WWW-Authenticate` (RFC 9110 требует его на любом 401) | открыто, решение по контракту |
| F4 — аноним `GET /api/auth/login` → 401, а не 405 | открыто, неоднозначность контракта |
| F5 — пути `/actuator/*` открыты, но actuator в Booking появится только с T-005 | закрыто слиянием с T-005 (actuator добавлен) |
| F6 — сборка `ErrorDto` повторена в `SecurityErrorHandler` и `GlobalExceptionHandler` (DRY) | открыто, T-090 |
| F7 — `@Transactional` на `login` держит соединение из пула во время BCrypt (~80 мс) | по логу — «правка при слиянии»; в `feat/wave2` аннотация на месте: **не закрыто** |
| F8 — `UsernameNotFoundException` не по смыслу | открыто, T-090 |
| F9 — `// when / then` слитно в unit-тестах | открыто, T-090 |
| F10 — `SecurityErrorHandler.handle` (403) не покрыт тестом: в цепочке он недостижим, 403 даёт `@PreAuthorize` | открыто, T-090 |
| Конфликт modify/delete `SpikeController` с T-005 | закрыто в `8459624`: оставлен `spike-recommend` до T-021 |

## Оркестрация в этом тикете

- **Облачная сессия по умолчанию**, параллельно с тремя другими. Ветка от `feat/wave1` @ `a638a81`,
  границы — только `booking-service/**`, без новых зависимостей.
- **Ред. 28.10 по ревью волны 1.** В тикет заранее внесены уроки прошлого ревью: открыть все пути документации,
  `forward-headers-strategy`, тест на прод-конфиге без `TestSecurityConfig`, системные часы для настоящих токенов.
  Ту же редакцию получил T-020, поэтому два сервиса закрыли одинаковые дыры одинаково.
- **Заморозка контракта**: коды `INVALID_CREDENTIALS`, `USERNAME_TAKEN`, тело `AuthResponse` и список открытых путей
  взяты из `errors.md`/`security.md`. Gateway-агрегатор (T-012) и Booking писались независимо и сошлись.
- **Независимое ревью облаком.** Ревьюер писал временный тест-«зонд» на прод-цепочке. Им найден F2:
  ADMIN-токен с несуществующим `uid` → 200. Ни один тест ветки этот сценарий не проверял.
- **Пробное слияние волны** нашло конфликт файлов с T-005 и падение теста F1, которого нет ни в одной ветке
  по отдельности. F1 закрыли в `feat/wave2` отдельным коммитом.
- **Что было бы лучше.** Пункт 4 тикета («убрать ping, если больше нигде не нужен — проверить тесты Gateway»)
  проверял только Gateway, а не соседние ветки волны. Удаление общего файла лучше явно закреплять за одним
  тикетом волны. F2 — противоречие тикета («в одном месте — резолвер») и контракта (`errors.md` говорит про весь
  сервис). Исполнитель следовал тикету; противоречие стоило ловить при подготовке тикета.

## Проверь себя

1. Зачем при неизвестном логине вызывается `passwordEncoder.matches(...)` с «пустым» хэшем, если результат всё равно 401?
2. Почему ошибку «нет токена» нельзя обработать в `@RestControllerAdvice`, а `AccessDeniedException` от `@PreAuthorize` можно?
3. Что будет, если в `GlobalExceptionHandler` убрать метод, перебрасывающий `AuthenticationException`?
4. ADMIN удалён из БД, его токен ещё действует. Что он получит на `GET /api/bookings` и на `GET /api/users` и почему по-разному?
5. (в стиле итогового теста) Пользователь прошёл аутентификацию, но у него нет роли для вызова метода.
   Какой HTTP-статус корректен?
   - а) 400 Bad Request
   - б) 401 Unauthorized
   - в) 403 Forbidden
   - г) 404 Not Found

<details><summary>Ответы</summary>

1. Чтобы время ответа не отличалось. BCrypt занимает ~80 мс, и без вызова неизвестный логин отвечал бы
   мгновенно: по времени можно было бы перебором выяснить, какие логины существуют.
2. «Нет токена» отвергают фильтры Security до `DispatcherServlet`, а advice видит только исключения внутри MVC.
   `@PreAuthorize` срабатывает на вызове метода контроллера, то есть внутри MVC, поэтому
   `GlobalExceptionHandler.handleAccessDenied` его видит.
3. `UsernameNotFoundException` из резолвера поймает общий обработчик `Exception.class`, и клиент получит
   500 `INTERNAL_ERROR` вместо 401.
4. `/api/bookings`: метод принимает `AuthenticatedUser`, резолвер вызывает `existsById` → 401. `/api/users`: такого
   параметра нет, проверка не выполняется, роль ADMIN в токене есть → 200 (finding F2, окно до часа).
5. в) 403 Forbidden (`module_05:94-110`: 401 — не аутентифицирован, 403 — прав не хватает).
</details>
