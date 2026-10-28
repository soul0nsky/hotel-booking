# T-004 — JWT RS256: выпуск в Booking, проверка в Hotel, Booking и Gateway: разбор

> Тикет: `work/tasks/T-004-jwt-rsa.md` · Исполнитель: облачная сессия Claude Code (по логу — Opus, effort medium; в тикете запланирован `implementer`/Sonnet), cloud ·
> Коммит в main: `2569f05 feat(security): issue RS256 JWT in booking and verify it in every service` · Дата: 2026-10-28

Ссылки `файл:строка` даны по ветке `origin/feat/jwt-rsa` (база `cbcf66d`). В `main` код попал через
пробное слияние `integ/wave1`, и одна строка там отличается: бин `clock` из `JwtConfig` удалён (см. «Что поймал ревью»).

## Что сделано

| Файл | Что это | Зачем |
|---|---|---|
| `booking-service/src/main/resources/keys/dev-private.pem`, `keys/public.pem` (в трёх модулях) | dev-пара RSA 2048: приватный ключ (PKCS#8) только в Booking, публичный — копия в Booking, Hotel, Gateway | Booking подписывает, все остальные проверяют подпись одним и тем же публичным ключом |
| `booking-service/.../config/JwtConfig.java:26-32` | бин `JwtEncoder` = `NimbusJwtEncoder` поверх JWK из приватного ключа | инструмент Spring Security, который умеет подписывать JWT |
| `booking-service/.../config/JwtProperties.java:7-8` | `@ConfigurationProperties("hotelbooking.security.jwt")`: `issuer`, `privateKeyLocation`, `ttl` | настройки токена в `application.yml`, а не в коде |
| `booking-service/.../service/JwtService.java:29-43` | выпуск токена: `iss`, `sub`, `uid`, `roles`, `iat`, `exp = iat + 1h`, заголовок `RS256` | claims по ADR-002, срок 1 час по ТЗ |
| `booking-service/.../service/SpikeAuthService.java:17-35` | два захардкоженных пользователя `spike-user`/`spike-admin`, пароль `spike` | заглушка входа до фазы 3 (настоящих пользователей ещё нет) |
| `booking-service/.../controller/AuthController.java:27-34` | `POST /api/auth/login` → 200 + `TokenResponse` или 401 без тела | точка выдачи токена |
| `booking-service/.../config/SecurityConfig.java:29-48` | `SecurityFilterChain`: stateless, CSRF off, `permitAll` для входа и health, остальное `authenticated`, Resource Server | Booking сам проверяет токены, которые выпускает |
| `hotel-service/.../config/SecurityConfig.java:29-48` | такая же цепочка в Hotel + `@EnableMethodSecurity` | Hotel проверяет JWT сам, даже за Gateway |
| `*/config/SecurityConfig.java:57-61` (booking, hotel), `gateway/.../SecurityConfig.java:47-51` | бин `OAuth2TokenValidator<Jwt>` = `JwtIssuerValidator("booking-service")` | проверка claim `iss` |
| `*/config/SecurityConfig.java:63-70` (booking, hotel) | конвертер: claim `roles` → `ROLE_*` | без него `hasRole('ADMIN')` не сработает |
| `gateway/.../config/SecurityConfig.java:24-41` | реактивная `SecurityWebFilterChain` (WebFlux) | ранний 401 на входе в систему |
| `hotel-service/.../controller/SpikeController.java:18-22` | `GET /api/hotels/admin-ping` с `@PreAuthorize("hasRole('ADMIN')")` | доказать 403 для USER и 200 для ADMIN |
| `*/application.yml` | `spring.security.oauth2.resourceserver.jwt.public-key-location: classpath:keys/public.pem` | откуда Resource Server берёт ключ проверки |
| `*/config/PublicKeyFingerprintTest.java:17-35` | SHA-256 файла `public.pem` = одна константа в трёх модулях | ловит ситуацию, когда копии ключа разошлись |
| `hotel-service/.../support/TestJwtKeys.java:29-100` (и в gateway) | RSA-пара, созданная при запуске тестов, и выпуск тестовых токенов | приватный dev-ключ Booking не копируется в чужие модули |
| `*/SecurityConfigTest.java`, `gateway/.../InternalPathBlockTest.java` | 401 без токена, с подделанной подписью, с чужим `iss`; 403/200 по ролям; INTERNAL-путь 401/404 | критерии приёмки тикета |

## Зачем

- Требование ТЗ: `session_work.md:158` — «JWT-аутентификация (срок действия токена — один час).»
- Требование ТЗ: `session_work.md:162` — «Каждый сервис проверяет JWT самостоятельно (Resource Server), Gateway выполняет маршрутизацию.»
- Требование ТЗ: `session_work.md:68` — «Security: Resource Server с проверкой JWT внутри каждого сервиса.»
- Требование ТЗ: `session_work.md:23` — «безопасной аутентификации и авторизации (JWT, роли: **USER** и **ADMIN**)»
- Требование ТЗ: `session_work.md:35` — Gateway осуществляет «прокси-передачу JWT в backend-сервисы, проверку доступа на входе и/или на сервисах».
- Критерий рубрики: №6 «Безопасность» — уровень 4 («Каждый сервис валидирует JWT (Resource Server); роли USER/ADMIN настроены на уровне эндпойнтов», 4 балла) закрыт полностью; заложена база для уровня 5 («Методная безопасность (@PreAuthorize), корректные статусы ошибок (401/403)», 5 баллов): `@EnableMethodSecurity` включён, 401/403 различаются, но тело ошибок пока формата по умолчанию (единый `ErrorDto` — T-012/T-020).
- Критерий рубрики: №5 «Gateway + Eureka» — вклад в уровень 5 («Маршрутизация через Gateway с фильтрами безопасности…», 5 баллов): на входе работает фильтр безопасности. Трассировки ещё нет.

## Как работает

### Ключи: почему RS256, а не общий секрет

RS256 — подпись **асимметричной** парой RSA. Подписать может только владелец приватного ключа (Booking),
проверить — любой, у кого есть публичный. Если бы выбрали HS256 (общий секрет), секрет пришлось бы
раздать Hotel и Gateway — и любой из них смог бы выпускать токены «от имени» Booking.

Публичный ключ в JWK Booking не читается из `public.pem`, а **вычисляется** из приватного:

```java
// booking-service/src/main/java/ru/mifi/hotelbooking/booking/config/JwtConfig.java:26-32
@Bean
public JwtEncoder jwtEncoder(JwtProperties properties)
    throws IOException, GeneralSecurityException {
  RSAPrivateKey privateKey = readPrivateKey(properties);
  RSAKey jwk = new RSAKey.Builder(derivePublicKey(privateKey)).privateKey(privateKey).build();
  return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
}
```

`derivePublicKey` (`JwtConfig.java:49-54`) берёт модуль и открытую экспоненту из `RSAPrivateCrtKey`.
Так подписывающая пара не может «разъехаться», а то, что `public.pem` действительно от этого ключа,
проверяет тест `JwtServiceTest.java:41` (декодирует выпущенный токен ключом из `public.pem`).

### Выпуск токена (Booking)

```
POST /api/auth/login {"username":"spike-user","password":"spike"}
  → AuthController.login (AuthController.java:27-34)
    → SpikeAuthService.login (SpikeAuthService.java:29-35) — Map двух пользователей, MessageDigest.isEqual
      → JwtService.issue (JwtService.java:29-43) — claims + RS256
        → NimbusJwtEncoder.encode → строка header.payload.signature
  ← 200 {"accessToken": "...", "tokenType": "Bearer", "expiresIn": 3600}
  ← 401 без тела, если пары логин/пароль нет
```

```java
// booking-service/src/main/java/ru/mifi/hotelbooking/booking/service/JwtService.java:29-43
public String issue(String username, long userId, List<String> roles) {
  // В JWT время в секундах; без усечения exp - iat в токене мог бы отличаться от ttl.
  Instant issuedAt = clock.instant().truncatedTo(ChronoUnit.SECONDS);
  JwtClaimsSet claims =
      JwtClaimsSet.builder()
          .issuer(properties.issuer())
          .subject(username)
          .claim("uid", userId)
          .claim("roles", roles)
          .issuedAt(issuedAt)
          .expiresAt(issuedAt.plus(properties.ttl()))
          .build();
  JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
  return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
}
```

Что значат claims: `iss` — кто выпустил (`booking-service`), `sub` — имя пользователя, `uid` — его id в БД
(понадобится в T-011 для «только свои брони»), `roles` — список ролей без префикса (`["USER"]`),
`iat`/`exp` — время выпуска и истечения в секундах Unix. `ttl: 1h` задан в
`booking-service/src/main/resources/application.yml:18`.

### Проверка токена (Hotel и Booking — сервлетный стек)

```java
// hotel-service/src/main/java/ru/mifi/hotelbooking/hotel/config/SecurityConfig.java:29-48
@Bean
public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
  return http.csrf(AbstractHttpConfigurer::disable)
      .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
      .authorizeHttpRequests(
          auth ->
              auth
                  // Иначе ответ 400/403 при error-dispatch на /error превращается в 401.
                  .dispatcherTypeMatchers(DispatcherType.ERROR)
                  .permitAll()
                  .requestMatchers(HttpMethod.POST, "/api/auth/**")
                  .permitAll()
                  .requestMatchers("/actuator/health/**")
                  .permitAll()
                  .anyRequest()
                  .authenticated())
      .oauth2ResourceServer(
          rs -> rs.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
      .build();
}
```

Путь запроса `GET /api/hotels/admin-ping` с заголовком `Authorization: Bearer <token>`:

```
DelegatingFilterProxy → FilterChainProxy → цепочка фильтров
  BearerTokenAuthenticationFilter: достаёт токен из заголовка
    → JwtDecoder (Boot строит из public-key-location):
         подпись RSA верна?            нет → 401
         exp/nbf в порядке?            нет → 401   (JwtTimestampValidator, валидатор по умолчанию)
         iss == "booking-service"?     нет → 401   (наш бин JwtIssuerValidator)
    → JwtAuthenticationConverter: roles ["USER"] → authorities [ROLE_USER]
    → SecurityContextHolder ← JwtAuthenticationToken
  AuthorizationFilter: anyRequest().authenticated() — пройдено
→ DispatcherServlet → SpikeController.adminPing
    @PreAuthorize("hasRole('ADMIN')"): ROLE_ADMIN есть? нет → AccessDeniedException → 403
```

Конвертер ролей — ключевая деталь. По умолчанию Spring берёт права из claim `scope`/`scp` с префиксом
`SCOPE_`. В наших токенах роли лежат в `roles`, а `hasRole('ADMIN')` ищет право `ROLE_ADMIN`
(module_05:481-496: «роли = полномочия с префиксом `ROLE_`»). Поэтому:

```java
// hotel-service/src/main/java/ru/mifi/hotelbooking/hotel/config/SecurityConfig.java:63-70
private static Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter() {
  JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
  authorities.setAuthoritiesClaimName("roles");
  authorities.setAuthorityPrefix("ROLE_");
  JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
  converter.setJwtGrantedAuthoritiesConverter(authorities);
  return converter;
}
```

Почему `dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()`: когда контроллер падает (например, битый
JSON при входе → 400), Tomcat делает внутренний повторный проход на `/error`. Без этого правила
повторный проход тоже требует токен, и клиент вместо 400 получил бы 401.

Почему `csrf.disable` и `STATELESS`: CSRF-атака эксплуатирует cookie, которые браузер подставляет сам
(module_05:94-110). Токен в заголовке `Authorization` браузер сам не подставляет, а сессий у API нет,
так что CSRF-защита только мешала бы POST-запросам.

### Проверка issuer: что сработало (п. 7 тикета)

Тикет предлагал «свойством или бином `JwtDecoder`». Агент выяснил, что в Boot 3.5 при
`public-key-location` свойство `issuer-uri` не помогает, и выбрал третий путь — бин-валидатор:

```java
// hotel-service/src/main/java/ru/mifi/hotelbooking/hotel/config/SecurityConfig.java:50-61
/**
 * Boot при {@code public-key-location} игнорирует {@code issuer-uri} (валидаторы — только {@code
 * JwtValidators.createDefault()}), но добавляет к декодеру все бины {@code
 * OAuth2TokenValidator<Jwt>}. Так issuer проверяется без собственного {@code JwtDecoder}.
 * Свойство {@code issuer-uri} рядом с {@code public-key-location} ломает старт декодера: Boot
 * выбирает OIDC discovery по адресу "booking-service".
 */
@Bean
public OAuth2TokenValidator<Jwt> issuerValidator(
    @Value("${hotelbooking.security.jwt.issuer}") String issuer) {
  return new JwtIssuerValidator(issuer);
}
```

Ревью отметило, что объяснение в комментарии неточное (см. ниже), но сам механизм работает — это
доказывает тест `ping_foreignIssuer_returns401` (`hotel-service/.../config/SecurityConfigTest.java:74-85`):
токен подписан **тем же** ключом, но с `iss = "evil-service"` → 401.

### Gateway (реактивный стек)

Gateway работает на WebFlux (module_06:1480-1485), поэтому здесь не `HttpSecurity`/`SecurityFilterChain`,
а `ServerHttpSecurity`/`SecurityWebFilterChain`:

```java
// gateway/src/main/java/ru/mifi/hotelbooking/gateway/config/SecurityConfig.java:24-41
@Bean
public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
  return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
      .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
      .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
      .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
      .authorizeExchange(
          exchange ->
              exchange
                  .pathMatchers(HttpMethod.POST, "/api/auth/**")
                  .permitAll()
                  .pathMatchers("/actuator/health/**")
                  .permitAll()
                  .anyExchange()
                  .authenticated())
      .oauth2ResourceServer(rs -> rs.jwt(jwt -> {}))
      .build();
}
```

Роли Gateway **не** проверяет (`jwt -> {}` без конвертера) — это дело сервисов. Токен Gateway не меняет и
не «съедает»: заголовок `Authorization` уходит дальше в сервис как есть, и сервис проверяет его снова.

Порядок на Gateway важен: Security — это `WebFilter`, он срабатывает **раньше** маршрутизации и
`GlobalFilter`-ов (T-003). Поэтому INTERNAL-путь:

```
POST /api/rooms/1/release
  без токена    → SecurityWebFilterChain → 401   (до InternalPathBlockFilter)
  с токеном     → Security пропустил → InternalPathBlockFilter (T-003) → 404
  //1/release   → StrictServerWebExchangeFirewall → 400 (ещё раньше всего)
```

Это закреплено в `gateway/src/test/java/ru/mifi/hotelbooking/gateway/InternalPathBlockTest.java:34-85`.

### Защита в глубину

```
клиент ──Bearer──► Gateway :8080 ──(тот же Bearer)──► Hotel :8081
                   проверка 1:                        проверка 2:
                   подпись, exp, iss                  подпись, exp, iss, роли (@PreAuthorize)
клиент ──────────────────────────────────────────────► Hotel :8081 напрямую → 401 без токена
```

Прямой вызов Hotel на 8081 без токена — 401 (`SecurityConfigTest.java:36-46`): сервис не доверяет
тому, что «раз запрос дошёл, значит Gateway его проверил».

### Тесты без копирования приватного ключа

Hotel и Gateway не должны иметь приватный ключ Booking. Тесты создают **свою** пару при запуске
(`hotel-service/.../support/TestJwtKeys.java:69-91`), пишут публичную часть во временный PEM и
подменяют свойство:

```java
// hotel-service/src/test/java/ru/mifi/hotelbooking/hotel/config/SecurityConfigTest.java:29-34
@DynamicPropertySource
static void jwtProperties(DynamicPropertyRegistry registry) {
  registry.add(
      "spring.security.oauth2.resourceserver.jwt.public-key-location",
      TestJwtKeys::publicKeyLocation);
}
```

Подделка подписи меняет символ **в середине** подписи (`TestJwtKeys.java:59-67`): последний символ
base64url несёт неиспользуемые биты, и его замена может не изменить подпись — тест стал бы вырожденным.

### Что при ошибке

| Ситуация | Где ловится | Ответ |
|---|---|---|
| нет заголовка `Authorization` | `anyRequest().authenticated()` → entry point | 401 |
| подпись не сходится / токен просрочен / чужой `iss` | `JwtDecoder` + валидаторы | 401 |
| токен валиден, роли не хватает | `@PreAuthorize` → `AccessDeniedException` | 403 |
| неверный логин/пароль на `/api/auth/login` | `AuthController.java:33` | 401 без тела |
| `//` в пути на Gateway | firewall Spring Security | 400 |

Тела 401/403 пока стандартные (п. 5 тикета) — единый `ErrorDto` для них запланирован на фазу 2.

Теория: module_05:389-436 — современная конфигурация через `@Bean SecurityFilterChain` вместо устаревшего
`WebSecurityConfigurerAdapter` (так и сделано); module_05:539-568 — `@EnableMethodSecurity` +
`@PreAuthorize("hasRole('ADMIN')")` (стоят в `SecurityConfig.java:26` и `SpikeController.java:19`);
module_05:1302-1316 — Resource Server + JWT: «ресурс-сервер сам проверяет подпись и читает claims»
(ровно это делают все три модуля через `public-key-location`); module_05:1133-1141 — access token
предъявляется в `Authorization: Bearer <token>`; module_05:94-110 — 401 = не аутентифицирован,
403 = прав не хватает.

## Решения агента

| Решение | Альтернативы | Почему так |
|---|---|---|
| RS256, приватный ключ только в Booking | HS256 с общим секретом во всех модулях | при общем секрете любой сервис мог бы выпускать токены; ADR-002 |
| Публичная часть JWK вычисляется из приватного ключа (`JwtConfig.java:45-54`) | читать `public.pem` и собрать пару из двух файлов | пара для подписи не может разойтись; соответствие `public.pem` проверяет тест |
| Issuer — бином `JwtIssuerValidator` (`SecurityConfig.java:57-61`) | свойство `issuer-uri`; собственный бин `JwtDecoder` с `JwtValidators.createDefaultWithIssuer` | `issuer-uri` рядом с `public-key-location` уводит Boot в OIDC discovery и ломает старт; бин-валидатор короче своего декодера и оставляет автоконфигурацию Boot |
| `iat` усечён до секунд (`JwtService.java:31`) | брать `Instant` как есть | в JWT время в секундах; без усечения `exp - iat` мог бы не быть ровно 3600 |
| `Clock` — бин, внедряется в `JwtService` | `Instant.now()` внутри метода | тест фиксирует время (`JwtServiceTest.java:35`) |
| Пароль спайка сравнивается `MessageDigest.isEqual` (`SpikeAuthService.java:37-41`) | `String.equals` | сравнение за постоянное время, без раннего выхода (защита от атаки по времени) |
| Неверный вход — 401 без тела (`AuthController.java:33`) | `ErrorDto` | формат ошибок — фаза 2 (п. 5 тикета) |
| Тестовая RSA-пара создаётся при запуске тестов (`TestJwtKeys`) | скопировать `dev-private.pem` в тесты Hotel/Gateway | приватный ключ не расползается по модулям |
| `PublicKeyFingerprintTest` — SHA-256 копий `public.pem` | доверять, что копии одинаковые | три копии одного файла легко рассинхронизировать; тест сразу падает |
| Gateway не проверяет роли | конвертер ролей и правила `hasRole` на Gateway | роли — дело сервисов (ADR-002); на Gateway дублировалась бы логика доступа |
| `//` на Gateway → 400 от firewall, вынесено в отдельный тест (`InternalPathBlockTest.java:55-70`) | ослабить `StrictServerWebExchangeFirewall` ради единого 404 | путь всё равно не доходит до Hotel; ослаблять защиту ради кода ответа хуже |

## Что поймал ревью

Отдельного файла `REVIEW.md` нет: ревью `spec-reviewer` (Opus) шло локально, findings записаны в логе
`work/logs/T-004.md` (2026-10-28 23:40). Всего 11 findings.

| Finding | Как исправлено |
|---|---|
| **Блокирует**: при слиянии с T-011 в Booking два бина `clock` (`JwtConfig.java:34-37` из T-004 и `ClockConfig` из T-011) — контекст не стартует | исправлено оркестратором в `integ/wave1` до коммита: бин удалён из `JwtConfig`, остался `ClockConfig` (`Clock.systemDefaultZone()` по контракту). В `main` в `JwtConfig` бина `clock` нет |
| Открытые пути не совпадают с `security.md` (Swagger/docs и actuator закрыты токеном) | не закрыто в T-004; перенесено в T-012/T-013/T-020 |
| 401 без `ErrorDto` | по плану (п. 5 тикета); перенесено в T-012/T-013/T-020 |
| Фиксированный `Clock` в тестах конфликтует с `JwtTimestampValidator` (валидатор сверяет `exp` с реальным временем) | перенесено в правки следующих тикетов (T-012/T-013/T-020) |
| Срезы `@WebMvcTest` не видят прод-цепочку безопасности | перенесено в T-012/T-013/T-020 |
| Косметика: объяснение `issuer-uri` в комментарии неточно (Boot при `issuer-uri` игнорирует `public-key-location`, а не наоборот) | не исправлено, перенесено |
| Косметика: `logout` в цепочке не выключен; `TokenResponse` ≠ `AuthResponse` из контракта | → T-013 |
| `//` на Gateway → 400 пустым телом | отклонение **принято** (firewall ослаблять хуже); тело `ErrorDto` → T-012 |

## Оркестрация в этом тикете

- **Облачная сессия.** Первая облачная сессия проекта: решение пользователя 28.10 тратить облачный кредит.
  Запуск из CLI `claude --cloud "$(cat reports/T-004-prompt.md)"`; понадобился TTY (`script -q`) и разовый
  trust-диалог папки. Облако берёт код с GitHub, поэтому перед стартом `main` (`cbcf66d`) был запушен.
- **Самодостаточный промпт.** Облако не видит `work/`, поэтому оркестратор собрал `reports/T-004-prompt.md`
  по шаблону `templates/CLOUD_PROMPT.md`: тикет + выжимка ADR-002 + правила кода и тестов.
- **Сбой первого запуска.** Без установленного Claude GitHub App в клоне не было `origin`, и запушить ветку
  было некуда. После установки App ветка ушла под нейтральным именем `feat/jwt-rsa` (GIT_FLOW ред. 4).
- **Модель.** В тикете стоит `implementer`/Sonnet, но облачная сессия работает моделью по умолчанию — по логу
  Opus с effort medium. Для security-спайка с тонкостями автоконфигурации Boot (issuer, error-dispatch,
  firewall) более сильная модель оказалась кстати: все три тонкости агент нашёл и задокументировал сам.
- **Ветка от общей базы.** T-004, T-010 и T-011 стартовали от одного `cbcf66d` и шли параллельно; границы
  тикетов развели модули (T-010 и T-011 не трогали Security), но `pom.xml`/`application.yml` пересекались.
- **Проверка у оркестратора.** Ветка в отдельном worktree, `JAVA_HOME=17 mvn -q clean verify` rc=0
  (гейт Spotless входит в `verify`), правки только в разрешённых модулях.
- **Пробное слияние волны.** T-004 → T-010 → T-011 в локальную `integ/wave1`: текстовые конфликты в `pom.xml`,
  `application.yml`, `*ApplicationTest` и **семантический** — два бина `clock`. Git его не видит: файлы разные,
  конфликт только в контексте Spring. Поймал его прогон `clean verify` после слияния (237 тестов).
- **Независимое ревью.** `spec-reviewer` (Opus) с чистым контекстом сверял ветку с контрактом `security.md`.
- **Squash.** В `main` — один коммит `2569f05` из проверенного `integ/wave1` (дерево идентично), затем
  `check-git-flow` OK.
- **Что было бы лучше.** Заморозить в контракте, кто владеет общим бином `Clock`, до запуска параллельных
  тикетов — тогда «блокирующего» finding не было бы. И сразу записать в тикет, что открытые пути берутся
  из `security.md` целиком (docs, actuator), а не только из п. 3–4.

## Проверь себя

1. Почему Hotel и Gateway могут проверить токен, но не могут его выпустить? Что изменилось бы при HS256?
2. Что будет, если убрать из `SecurityConfig` Hotel вызов `jwtAuthenticationConverter(...)`: какой ответ
   получит ADMIN-токен на `GET /api/hotels/admin-ping` и почему?
3. Что будет, если на Gateway отправить `POST /api/rooms/1/release` без токена, а потом с валидным токеном?
   Почему ответы разные и в каком порядке работают фильтры?
4. Зачем в цепочке строка `.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()`? Что получит клиент,
   приславший битый JSON на `/api/auth/login`, если её убрать?
5. (стиль итогового теста) Пользователь с валидным JWT и ролью USER вызывает метод с
   `@PreAuthorize("hasRole('ADMIN')")`. Какой HTTP-статус он получит?
   - A) 400 Bad Request
   - B) 401 Unauthorized
   - C) 403 Forbidden
   - D) 404 Not Found

<details><summary>Ответы</summary>

1. Подпись RS256 создаётся приватным ключом, а проверяется публичным. Приватный ключ есть только в Booking
   (`booking-service/src/main/resources/keys/dev-private.pem`), у Hotel и Gateway — только `public.pem`. С HS256 один
   и тот же секрет и подписывает, и проверяет. Его пришлось бы раздать всем модулям, и любой из них смог бы
   выпустить токен с `roles=["ADMIN"]`.
2. 403. Без конвертера Spring берёт права из claim `scope`/`scp` с префиксом `SCOPE_`. В токене их нет, поэтому
   права будут пустыми, `ROLE_ADMIN` не появится и `hasRole('ADMIN')` откажет. Аутентификация при этом прошла
   (подпись верна), так что ответ — 403, а не 401.
3. Без токена — 401: Security как `WebFilter` срабатывает раньше маршрутизации и `GlobalFilter`-ов, и до
   `InternalPathBlockFilter` дело не доходит. С токеном Security пропускает, и `InternalPathBlockFilter` из T-003
   отвечает 404 (`InternalPathBlockTest.java:34-53, 74-85`).
4. При ошибке контроллера Tomcat делает внутренний проход на `/error` с типом `ERROR`. Без этого правила проход
   требует аутентификации, а вход (`/api/auth/login`) идёт без токена. Вместо 400 клиент получит 401, и причина
   ошибки скроется.
5. C) 403 Forbidden. Пользователь аутентифицирован, но прав не хватает (module_05:94-110). 401 — когда токена
   нет или он невалиден.
</details>
