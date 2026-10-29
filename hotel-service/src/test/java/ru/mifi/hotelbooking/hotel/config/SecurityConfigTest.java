package ru.mifi.hotelbooking.hotel.config;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import ru.mifi.hotelbooking.hotel.entity.Room;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;
import ru.mifi.hotelbooking.hotel.support.TestData;
import ru.mifi.hotelbooking.hotel.support.TestJwtKeys;

/**
 * Боевая цепочка безопасности без тестовой подмены: настоящие токены, подписанные тестовой парой
 * ключей. Часы — системные: {@code JwtTimestampValidator} сверяет exp с текущим временем.
 */
@SpringBootTest(properties = "eureka.client.enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityConfigTest {

  private static final String RELEASE_BODY =
      """
      {"bookingId":1,"requestId":"1:1"}
      """;

  @Autowired private MockMvc mockMvc;
  @Autowired private HotelRepository hotelRepository;
  @Autowired private RoomRepository roomRepository;
  @Autowired private RoomReservationRepository reservationRepository;
  @Autowired private JdbcTemplate jdbcTemplate;

  @DynamicPropertySource
  static void jwtProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.security.oauth2.resourceserver.jwt.public-key-location",
        TestJwtKeys::publicKeyLocation);
  }

  @Test
  @DisplayName("Без токена Hotel сам отвечает 401, не полагаясь на Gateway")
  void getHotels_noToken_returns401() throws Exception {
    // given — запрос без заголовка Authorization

    // when
    ResultActions result = mockMvc.perform(get("/api/hotels"));

    // then
    result.andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("Валидный токен USER открывает список отелей")
  void getHotels_validUserToken_returns200() throws Exception {
    // given
    String token = TestJwtKeys.token(TestJwtKeys.ISSUER, "USER");

    // when
    ResultActions result = mockMvc.perform(get("/api/hotels").header(bearer(), token(token)));

    // then
    result.andExpect(status().isOk());
  }

  @Test
  @DisplayName(
      "Токен с изменённым символом подписи — 401, причина отказа в WWW-Authenticate не раскрыта")
  void getHotels_tamperedSignature_returns401() throws Exception {
    // given
    String token = TestJwtKeys.withTamperedSignature(TestJwtKeys.token(TestJwtKeys.ISSUER, "USER"));

    // when
    ResultActions result = mockMvc.perform(get("/api/hotels").header(bearer(), token(token)));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
  }

  @Test
  @DisplayName("Токен чужого издателя, подписанный тем же ключом, отклоняется с 401")
  void getHotels_foreignIssuer_returns401() throws Exception {
    // given
    String token = TestJwtKeys.token("evil-service", "USER");

    // when
    ResultActions result = mockMvc.perform(get("/api/hotels").header(bearer(), token(token)));

    // then
    result.andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("Токен USER на /api/hotels/stats — 403: роли из claim roles становятся ROLE_*")
  void getStats_userToken_returns403() throws Exception {
    // given
    String token = TestJwtKeys.token(TestJwtKeys.ISSUER, "USER");

    // when
    ResultActions result = mockMvc.perform(get("/api/hotels/stats").header(bearer(), token(token)));

    // then
    result.andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("Токен ADMIN на /api/hotels/stats — 200")
  void getStats_adminToken_returns200() throws Exception {
    // given
    String token = TestJwtKeys.token(TestJwtKeys.ISSUER, "ADMIN");

    // when
    ResultActions result = mockMvc.perform(get("/api/hotels/stats").header(bearer(), token(token)));

    // then
    result.andExpect(status().isOk());
  }

  @Test
  @DisplayName("jwt() с ROLE_ADMIN проходит @PreAuthorize на /api/hotels/stats")
  void getStats_mockJwtWithAdminRole_returns200() throws Exception {
    // given
    SimpleGrantedAuthority admin = new SimpleGrantedAuthority("ROLE_ADMIN");

    // when
    ResultActions result = mockMvc.perform(get("/api/hotels/stats").with(jwt().authorities(admin)));

    // then
    result.andExpect(status().isOk());
  }

  @Test
  @DisplayName("INTERNAL-путь Hotel без токена при прямом вызове — 401")
  void release_noToken_returns401() throws Exception {
    // given — запрос без заголовка Authorization

    // when
    ResultActions result = mockMvc.perform(post("/api/rooms/1/release"));

    // then
    result.andExpect(status().isUnauthorized());
  }

  @ParameterizedTest(name = "{0} {1}")
  @CsvSource({
    "POST, /api/rooms/1/confirm-availability",
    "POST, /api/rooms/1/release",
    "GET, /api/hotels/1/stats",
    "GET, /api/hotels/stats"
  })
  @DisplayName("Пути резерваций и статистики без токена — 401 UNAUTHORIZED в ErrorDto")
  void reservationAndStatsPaths_noToken_return401ErrorDto(String method, String path)
      throws Exception {
    // given — запрос без заголовка Authorization

    // when
    ResultActions result = mockMvc.perform(request(HttpMethod.valueOf(method), path));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")))
        .andExpect(jsonPath("$.status").value(401))
        .andExpect(jsonPath("$.error").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.path").value(path));
  }

  // /api/auth/** открыт только в booking и gateway; в Hotel таких путей нет
  @Test
  @DisplayName("POST /api/auth/login в Hotel без токена — 401, путь не открыт")
  void authLogin_noToken_returns401() throws Exception {
    // given — запрос без заголовка Authorization

    // when
    ResultActions result =
        mockMvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("Без токена — 401 UNAUTHORIZED в формате ErrorDto и WWW-Authenticate: Bearer")
  void hotels_noToken_returns401ErrorDto() throws Exception {
    // when
    ResultActions result = mockMvc.perform(get("/api/hotels"));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")))
        .andExpect(jsonPath("$.status").value(401))
        .andExpect(jsonPath("$.error").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.path").value("/api/hotels"));
  }

  @Test
  @DisplayName(
      "USER-токен на ADMIN-метод — 403 ErrorDto: @EnableMethodSecurity боевого конфига работает")
  void createHotel_userToken_returns403ErrorDto() throws Exception {
    // given
    String token = TestJwtKeys.token(TestJwtKeys.ISSUER, "USER");

    // when
    ResultActions result =
        mockMvc.perform(
            post("/api/hotels")
                .header(bearer(), token(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Отель\",\"address\":\"Адрес\",\"city\":\"Казань\"}"));

    // then
    result
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.error").value("FORBIDDEN"))
        .andExpect(jsonPath("$.path").value("/api/hotels"));
  }

  @Test
  @DisplayName("Спецификация /v3/api-docs открыта без токена — её забирает агрегатор Gateway")
  void apiDocs_noToken_returns200() throws Exception {
    // when
    ResultActions result = mockMvc.perform(get("/v3/api-docs"));

    // then
    result.andExpect(status().isOk()).andExpect(jsonPath("$.openapi").exists());
  }

  // README §«Служебные пути»: оба пути должны не только пропускаться Security, но и отвечать
  @ParameterizedTest
  @ValueSource(strings = {"/actuator/health", "/actuator/info"})
  @DisplayName("Открытые пути actuator отвечают без токена — 200")
  void get_openActuatorPathWithoutToken_returns200(String path) throws Exception {
    // given — запрос без заголовка Authorization

    // when
    ResultActions result = mockMvc.perform(get(path));

    // then
    result.andExpect(status().isOk());
  }

  @Test
  @DisplayName("Swagger UI открыт без токена")
  void swaggerUi_noToken_isNotUnauthorized() throws Exception {
    // when
    ResultActions result = mockMvc.perform(get("/swagger-ui/index.html"));

    // then
    result.andExpect(status().isOk());
  }

  @Test
  @DisplayName("USER и ADMIN на INTERNAL release напрямую в Hotel — 403 ErrorDto (ADR-003)")
  void release_userAndAdminTokens_return403() throws Exception {
    // given
    String user = TestJwtKeys.token(TestJwtKeys.ISSUER, "USER");
    String admin = TestJwtKeys.token(TestJwtKeys.ISSUER, "ADMIN");

    // when
    ResultActions asUser = mockMvc.perform(release(1L, user));
    ResultActions asAdmin = mockMvc.perform(release(1L, admin));

    // then
    asUser.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    asAdmin.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("Сервисный токен на INTERNAL release — 200")
  void release_serviceToken_returns200() throws Exception {
    // given
    TestData data =
        new TestData(hotelRepository, roomRepository, reservationRepository, jdbcTemplate);
    data.clear();
    Room room = data.room(data.hotel("Тестовый"), "101", 0, true);
    String service = TestJwtKeys.token(TestJwtKeys.ISSUER, "SERVICE");

    // when
    ResultActions result = mockMvc.perform(release(room.getId(), service));

    // then
    result.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RELEASED"));
  }

  @Test
  @DisplayName("Сервисный токен на пользовательские GET /api/rooms и /api/rooms/{id} — 403")
  void rooms_serviceToken_returns403() throws Exception {
    // given
    String service = TestJwtKeys.token(TestJwtKeys.ISSUER, "SERVICE");

    // when
    ResultActions list = mockMvc.perform(get("/api/rooms").header(bearer(), token(service)));
    ResultActions one = mockMvc.perform(get("/api/rooms/1").header(bearer(), token(service)));

    // then
    list.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    one.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
  }

  @ParameterizedTest(name = "{0} {1}")
  @CsvSource({
    "SERVICE, /api/undeclared",
    "SERVICE, /api/hotels/1/undeclared",
    "ADMIN, /undeclared",
    "USER, /actuator/env"
  })
  @DisplayName("Путь без правила закрыт: вне своей зоны роль получает 403, а не 404 контроллера")
  void get_pathOutsideRoleZone_returns403(String role, String path) throws Exception {
    // given
    String token = TestJwtKeys.token(TestJwtKeys.ISSUER, role);

    // when
    ResultActions result = mockMvc.perform(get(path).header(bearer(), token(token)));

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("Путь без правила без токена — 401, а не 403: сначала аутентификация")
  void get_undeclaredPathWithoutToken_returns401() throws Exception {
    // given — запрос без заголовка Authorization

    // when
    ResultActions result = mockMvc.perform(get("/undeclared"));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("За Gateway Location строится от X-Forwarded-*: указывает на адрес Gateway")
  void createHotel_forwardedHeaders_locationPointsToGateway() throws Exception {
    // given
    String admin = TestJwtKeys.token(TestJwtKeys.ISSUER, "ADMIN");

    // when
    ResultActions result =
        mockMvc.perform(
            post("/api/hotels")
                .header(bearer(), token(admin))
                .header("X-Forwarded-Proto", "https")
                .header("X-Forwarded-Host", "gateway.example")
                .header("X-Forwarded-Port", "8080")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Отель\",\"address\":\"Адрес\",\"city\":\"Казань\"}"));

    // then
    result
        .andExpect(status().isCreated())
        .andExpect(
            header()
                .string(
                    HttpHeaders.LOCATION, startsWith("https://gateway.example:8080/api/hotels/")));
  }

  private static MockHttpServletRequestBuilder release(Long roomId, String token) {
    return post("/api/rooms/{id}/release", roomId)
        .header(bearer(), token(token))
        .contentType(MediaType.APPLICATION_JSON)
        .content(RELEASE_BODY);
  }

  private static String bearer() {
    return HttpHeaders.AUTHORIZATION;
  }

  private static String token(String token) {
    return "Bearer " + token;
  }
}
