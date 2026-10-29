package ru.mifi.hotelbooking.booking.config;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.repository.UserRepository;
import ru.mifi.hotelbooking.booking.security.JwtService;
import ru.mifi.hotelbooking.booking.security.ServiceTokenProvider;

/**
 * Прод-конфигурация безопасности без {@code TestSecurityConfig}: здесь {@code @PreAuthorize}
 * работает только благодаря {@code @EnableMethodSecurity} из {@link SecurityConfig}. Часы системные
 * — токены настоящие, {@code JwtTimestampValidator} сверяет их с текущим временем.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityConfigTest {

  private static final String USERS = "/api/users";
  private static final String BOOKINGS = "/api/bookings";

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtEncoder jwtEncoder;
  @Autowired private UserRepository userRepository;
  @Autowired private JwtService jwtService;
  @Autowired private ServiceTokenProvider serviceTokenProvider;

  @AfterEach
  void cleanUp() {
    userRepository.deleteAll();
  }

  @Test
  @DisplayName("Без токена на /api/users — 401 UNAUTHORIZED в ErrorDto и WWW-Authenticate: Bearer")
  void getUsers_noToken_returns401ErrorDto() throws Exception {
    // given — запрос без заголовка Authorization

    // when
    ResultActions result = mockMvc.perform(get(USERS));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
        .andExpect(jsonPath("$.status").value(401))
        .andExpect(jsonPath("$.error").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.path").value(USERS))
        .andExpect(jsonPath("$.timestamp").exists());
  }

  @Test
  @DisplayName(
      "Настоящий USER-токен на ADMIN-метод — 403 FORBIDDEN в ErrorDto (прод-MethodSecurity)")
  void getUsers_userToken_returns403ErrorDto() throws Exception {
    // given
    String token = register("alice");

    // when
    ResultActions result =
        mockMvc.perform(get(USERS).header(HttpHeaders.AUTHORIZATION, bearer(token)));

    // then
    result
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.error").value("FORBIDDEN"))
        .andExpect(jsonPath("$.path").value(USERS));
  }

  @Test
  @DisplayName("Токен с регистрации принимается самим Booking: dev-пара и public.pem согласованы")
  void getBookings_tokenFromRegister_returns200() throws Exception {
    // given
    String token = register("alice");

    // when
    ResultActions result =
        mockMvc.perform(get(BOOKINGS).header(HttpHeaders.AUTHORIZATION, bearer(token)));

    // then
    result.andExpect(status().isOk());
  }

  @Test
  @DisplayName("Токен с изменённым символом подписи — 401 UNAUTHORIZED в ErrorDto")
  void getBookings_tamperedSignature_returns401() throws Exception {
    // given
    String token = tamperSignature(register("alice"));

    // when
    ResultActions result =
        mockMvc.perform(get(BOOKINGS).header(HttpHeaders.AUTHORIZATION, bearer(token)));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
        .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("Токен с чужим iss, подписанный тем же dev-ключом, — 401")
  void getBookings_foreignIssuer_returns401() throws Exception {
    // given
    String token = signWithIssuer("evil-service");

    // when
    ResultActions result =
        mockMvc.perform(get(BOOKINGS).header(HttpHeaders.AUTHORIZATION, bearer(token)));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("Post-processor jwt() с ROLE_ADMIN проходит фильтр Resource Server и @PreAuthorize")
  void getUsers_mockAdminJwt_returns200() throws Exception {
    // given
    var admin = jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));

    // when
    ResultActions result = mockMvc.perform(get(USERS).with(admin));

    // then
    result.andExpect(status().isOk());
  }

  // Проверка удалённого пользователя стоит в конвертере JWT, а не в резолвере текущего
  // пользователя: /api/users резолвер не использует, и раньше такой токен давал здесь 200.
  @Test
  @DisplayName("Токен удалённого ADMIN на /api/users — 401 UNAUTHORIZED в ErrorDto")
  void getUsers_tokenOfDeletedAdmin_returns401ErrorDto() throws Exception {
    // given
    User admin = saveUser("root", Role.ADMIN);
    String token = jwtService.issue(admin.getUsername(), admin.getId(), List.of("ADMIN"));
    userRepository.delete(admin);

    // when
    ResultActions result =
        mockMvc.perform(get(USERS).header(HttpHeaders.AUTHORIZATION, bearer(token)));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
        .andExpect(jsonPath("$.status").value(401))
        .andExpect(jsonPath("$.error").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.path").value(USERS));
  }

  @Test
  @DisplayName("Токен существующего ADMIN на /api/users — 200")
  void getUsers_tokenOfExistingAdmin_returns200() throws Exception {
    // given
    User admin = saveUser("root", Role.ADMIN);
    String token = jwtService.issue(admin.getUsername(), admin.getId(), List.of("ADMIN"));

    // when
    ResultActions result =
        mockMvc.perform(get(USERS).header(HttpHeaders.AUTHORIZATION, bearer(token)));

    // then
    result.andExpect(status().isOk());
  }

  @ParameterizedTest
  @ValueSource(strings = {USERS, BOOKINGS})
  @DisplayName("Сервисный токен без uid — 403 по роли, а не 401 проверки удалённого пользователя")
  void serviceToken_withoutUid_returns403NotUnauthorized(String path) throws Exception {
    // given
    String token = serviceTokenProvider.token();

    // when
    ResultActions result =
        mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(token)));

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/actuator/circuitbreakers", "/actuator/retries"})
  @DisplayName("Actuator breaker'ов и ретраев: USER — 403 FORBIDDEN в ErrorDto")
  void resilienceActuator_user_returns403ErrorDto(String path) throws Exception {
    // given
    var user = jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"));

    // when
    ResultActions result = mockMvc.perform(get(path).with(user));

    // then
    result
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.error").value("FORBIDDEN"))
        .andExpect(jsonPath("$.path").value(path));
  }

  @ParameterizedTest(name = "{0} {1}")
  @CsvSource({
    "ROLE_SERVICE, /api/undeclared",
    "ROLE_SERVICE, /api/bookings",
    "ROLE_ADMIN, /undeclared",
    "ROLE_USER, /actuator/env"
  })
  @DisplayName("Путь без правила закрыт: вне своей зоны роль получает 403, а не 404 контроллера")
  void get_pathOutsideRoleZone_returns403(String role, String path) throws Exception {
    // given
    var token = jwt().authorities(new SimpleGrantedAuthority(role));

    // when
    ResultActions result = mockMvc.perform(get(path).with(token));

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/actuator/circuitbreakers", "/actuator/retries"})
  @DisplayName("Actuator breaker'ов и ретраев: ADMIN — 200")
  void resilienceActuator_admin_returns200(String path) throws Exception {
    // given
    var admin = jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));

    // when
    ResultActions result = mockMvc.perform(get(path).with(admin));

    // then
    result.andExpect(status().isOk());
  }

  @Test
  @DisplayName("/v3/api-docs без токена — 200: агрегатор Swagger на Gateway забирает спецификацию")
  void apiDocs_noToken_returns200() throws Exception {
    // given — запрос без заголовка Authorization

    // when
    ResultActions result = mockMvc.perform(get("/v3/api-docs"));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paths['/api/auth/register'].post").exists())
        .andExpect(jsonPath("$.paths['/api/auth/login'].post").exists());
  }

  @Test
  @DisplayName("Swagger UI без токена не отдаёт 401")
  void swaggerUi_noToken_isNotUnauthorized() throws Exception {
    // given — запрос без заголовка Authorization

    // when
    ResultActions result = mockMvc.perform(get("/swagger-ui.html"));

    // then — springdoc перенаправляет на /swagger-ui/index.html
    result.andExpect(status().is3xxRedirection());
  }

  private String register(String username) throws Exception {
    String response =
        mockMvc
            .perform(
                post("/api/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"username\":\"" + username + "\",\"password\":\"secret123\"}"))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(response, "$.accessToken");
  }

  private User saveUser(String username, Role role) {
    User user = new User();
    user.setUsername(username);
    user.setPassword("$2a$10$notUsedByTheseTestsBecauseTokensAreIssuedDirectly.");
    user.setRole(role);
    return userRepository.save(user);
  }

  private String signWithIssuer(String issuer) {
    Instant now = Instant.now();
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer(issuer)
            .subject("alice")
            .claim("uid", 1L)
            .claim("roles", List.of("USER"))
            .issuedAt(now)
            .expiresAt(now.plusSeconds(3600))
            .build();
    JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
    return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
  }

  // Символ в середине подписи: последний символ base64url несёт неиспользуемые биты.
  private static String tamperSignature(String token) {
    int index = token.lastIndexOf('.') + 10;
    char replacement = token.charAt(index) == 'A' ? 'B' : 'A';
    return token.substring(0, index) + replacement + token.substring(index + 1);
  }

  private static String bearer(String token) {
    return "Bearer " + token;
  }
}
