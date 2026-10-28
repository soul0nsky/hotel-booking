package ru.mifi.hotelbooking.hotel.config;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import ru.mifi.hotelbooking.hotel.support.TestJwtKeys;

@SpringBootTest(properties = "eureka.client.enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityConfigTest {

  @Autowired private MockMvc mockMvc;

  @DynamicPropertySource
  static void jwtProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.security.oauth2.resourceserver.jwt.public-key-location",
        TestJwtKeys::publicKeyLocation);
  }

  @Test
  @DisplayName("Без токена Hotel сам отвечает 401, не полагаясь на Gateway")
  void ping_noToken_returns401() throws Exception {
    // given — запрос без заголовка Authorization

    // when
    ResultActions result = mockMvc.perform(get("/api/hotels/ping"));

    // then
    result.andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("Валидный токен USER открывает ping")
  void ping_validUserToken_returns200() throws Exception {
    // given
    String token = TestJwtKeys.token(TestJwtKeys.ISSUER, "USER");

    // when
    ResultActions result = mockMvc.perform(get("/api/hotels/ping").header(bearer(), token(token)));

    // then
    result.andExpect(status().isOk());
  }

  @Test
  @DisplayName("Токен с изменённым символом подписи отклоняется с 401")
  void ping_tamperedSignature_returns401() throws Exception {
    // given
    String token = TestJwtKeys.withTamperedSignature(TestJwtKeys.token(TestJwtKeys.ISSUER, "USER"));

    // when
    ResultActions result = mockMvc.perform(get("/api/hotels/ping").header(bearer(), token(token)));

    // then
    result.andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("Токен чужого издателя, подписанный тем же ключом, отклоняется с 401")
  void ping_foreignIssuer_returns401() throws Exception {
    // given
    String token = TestJwtKeys.token("evil-service", "USER");

    // when
    ResultActions result = mockMvc.perform(get("/api/hotels/ping").header(bearer(), token(token)));

    // then
    result.andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("Токен USER на admin-ping — 403: роли из claim roles становятся ROLE_*")
  void adminPing_userToken_returns403() throws Exception {
    // given
    String token = TestJwtKeys.token(TestJwtKeys.ISSUER, "USER");

    // when
    ResultActions result =
        mockMvc.perform(get("/api/hotels/admin-ping").header(bearer(), token(token)));

    // then
    result.andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("Токен ADMIN на admin-ping — 200")
  void adminPing_adminToken_returns200() throws Exception {
    // given
    String token = TestJwtKeys.token(TestJwtKeys.ISSUER, "ADMIN");

    // when
    ResultActions result =
        mockMvc.perform(get("/api/hotels/admin-ping").header(bearer(), token(token)));

    // then
    result.andExpect(status().isOk());
  }

  @Test
  @DisplayName("jwt() с ROLE_ADMIN проходит @PreAuthorize на admin-ping")
  void adminPing_mockJwtWithAdminRole_returns200() throws Exception {
    // given
    SimpleGrantedAuthority admin = new SimpleGrantedAuthority("ROLE_ADMIN");

    // when
    ResultActions result =
        mockMvc.perform(get("/api/hotels/admin-ping").with(jwt().authorities(admin)));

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

  private static String bearer() {
    return HttpHeaders.AUTHORIZATION;
  }

  private static String token(String token) {
    return "Bearer " + token;
  }
}
