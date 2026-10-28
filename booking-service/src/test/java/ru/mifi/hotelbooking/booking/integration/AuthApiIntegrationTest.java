package ru.mifi.hotelbooking.booking.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.repository.BookingRepository;
import ru.mifi.hotelbooking.booking.repository.UserRepository;

/**
 * Регистрация и вход на прод-конфигурации безопасности и настоящих токенах {@code JwtService}. Часы
 * системные: {@code JwtTimestampValidator} сверяет {@code exp} с текущим временем.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthApiIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private UserRepository userRepository;
  @Autowired private BookingRepository bookingRepository;
  @Autowired private JwtDecoder jwtDecoder;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private Clock clock;

  @AfterEach
  void cleanUp() {
    bookingRepository.deleteAll();
    userRepository.deleteAll();
  }

  @Test
  @DisplayName("Регистрация — 201, пользователь USER с BCrypt-хэшем, claims токена по security.md")
  void register_valid_returns201AndTokenWithDbClaims() throws Exception {
    // given
    String body = credentials("alice", "secret123");

    // when
    ResultActions result = postJson("/api/auth/register", body);

    // then
    result
        .andExpect(status().isCreated())
        .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
        .andExpect(jsonPath("$.tokenType").value("Bearer"))
        .andExpect(jsonPath("$.expiresIn").value(3600));
    User stored = userRepository.findByUsername("alice").orElseThrow();
    assertThat(stored.getRole()).isEqualTo(Role.USER);
    assertThat(stored.getPassword()).startsWith("$2a$10$");
    Jwt jwt = jwtDecoder.decode(accessToken(result));
    assertThat(jwt.getSubject()).isEqualTo("alice");
    assertThat(jwt.<Number>getClaim("uid").longValue()).isEqualTo(stored.getId());
    assertThat(jwt.getClaimAsStringList("roles")).containsExactly("USER");
    assertThat(jwt.getClaimAsString("iss")).isEqualTo("booking-service");
    assertThat(jwt.getExpiresAt()).isEqualTo(jwt.getIssuedAt().plusSeconds(3600));
  }

  @Test
  @DisplayName("Повторная регистрация того же логина — 409 USERNAME_TAKEN, второй строки нет")
  void register_duplicateUsername_returns409() throws Exception {
    // given
    postJson("/api/auth/register", credentials("alice", "secret123"))
        .andExpect(status().isCreated());

    // when
    ResultActions result = postJson("/api/auth/register", credentials("alice", "other-pass1"));

    // then
    result.andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("USERNAME_TAKEN"));
    assertThat(userRepository.count()).isEqualTo(1);
  }

  @Test
  @DisplayName("Вход с верным паролем — 200 и токен того же пользователя")
  void login_validCredentials_returns200() throws Exception {
    // given
    postJson("/api/auth/register", credentials("alice", "secret123"))
        .andExpect(status().isCreated());
    Long id = userRepository.findByUsername("alice").orElseThrow().getId();

    // when
    ResultActions result = postJson("/api/auth/login", credentials("alice", "secret123"));

    // then
    result.andExpect(status().isOk()).andExpect(jsonPath("$.tokenType").value("Bearer"));
    Jwt jwt = jwtDecoder.decode(accessToken(result));
    assertThat(jwt.<Number>getClaim("uid").longValue()).isEqualTo(id);
    assertThat(jwt.getClaimAsStringList("roles")).containsExactly("USER");
  }

  @Test
  @DisplayName(
      "Неверный пароль и неизвестный логин — одинаковые 401 и тело (кроме timestamp и traceId)")
  void login_wrongPasswordAndUnknownUser_returnIdentical401() throws Exception {
    // given
    postJson("/api/auth/register", credentials("alice", "secret123"))
        .andExpect(status().isCreated());

    // when
    ResultActions wrongPassword = postJson("/api/auth/login", credentials("alice", "wrong-pass"));
    ResultActions unknownUser = postJson("/api/auth/login", credentials("ghost", "secret123"));

    // then
    wrongPassword
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error").value("INVALID_CREDENTIALS"))
        .andExpect(jsonPath("$.message").value("Invalid username or password"));
    unknownUser.andExpect(status().isUnauthorized());
    assertThat(bodyWithoutVolatileFields(unknownUser))
        .isEqualTo(bodyWithoutVolatileFields(wrongPassword));
  }

  @Test
  @DisplayName("Пароль длиннее 72 байт на входе — 401, а не 500 от BCrypt")
  void login_passwordOver72Bytes_returns401() throws Exception {
    // given
    postJson("/api/auth/register", credentials("alice", "secret123"))
        .andExpect(status().isCreated());

    // when
    ResultActions result = postJson("/api/auth/login", credentials("alice", "ж".repeat(40)));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error").value("INVALID_CREDENTIALS"));
  }

  @Test
  @DisplayName("Полный путь: регистрация → вход → GET /api/bookings со своими бронями")
  void registerLoginGetBookings_fullFlow_returnsOwnBookings() throws Exception {
    // given
    postJson("/api/auth/register", credentials("alice", "secret123"))
        .andExpect(status().isCreated());
    Long aliceId = userRepository.findByUsername("alice").orElseThrow().getId();
    Booking own = bookingRepository.save(booking(aliceId, LocalDate.now(clock)));
    String token = accessToken(postJson("/api/auth/login", credentials("alice", "secret123")));

    // when
    ResultActions result =
        mockMvc.perform(get("/api/bookings").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(own.getId()))
        .andExpect(jsonPath("$.content[0].userId").value(aliceId));
  }

  @Test
  @DisplayName("Токен пользователя, удалённого после выдачи, на /api/bookings — 401 UNAUTHORIZED")
  void getBookings_tokenOfDeletedUser_returns401() throws Exception {
    // given
    String token = accessToken(postJson("/api/auth/register", credentials("alice", "secret123")));
    userRepository.deleteAll();

    // when
    ResultActions result =
        mockMvc.perform(get("/api/bookings").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
        .andExpect(jsonPath("$.status").value(401))
        .andExpect(jsonPath("$.error").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.path").value("/api/bookings"));
  }

  private ResultActions postJson(String path, String body) throws Exception {
    return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private static String accessToken(ResultActions result) throws Exception {
    return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.accessToken");
  }

  private ObjectNode bodyWithoutVolatileFields(ResultActions result) throws Exception {
    ObjectNode body =
        (ObjectNode) objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    body.remove("timestamp");
    // traceId свой у каждого запроса (ADR-008), сравнивать его нельзя
    body.remove("traceId");
    return body;
  }

  private static String credentials(String username, String password) {
    return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
  }

  private static Booking booking(Long userId, LocalDate today) {
    Booking booking = new Booking();
    booking.setUserId(userId);
    booking.setRoomId(1L);
    booking.setStartDate(today.plusDays(10));
    booking.setEndDate(today.plusDays(12));
    booking.setStatus(BookingStatus.CONFIRMED);
    booking.setRequestId(UUID.randomUUID());
    return booking;
  }
}
