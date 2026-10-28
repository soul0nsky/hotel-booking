package ru.mifi.hotelbooking.booking.config;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = "eureka.client.enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityConfigTest {

  private static final String PING = "/api/bookings/ping";

  @Autowired private MockMvc mockMvc;

  @Autowired private JwtEncoder jwtEncoder;

  @Test
  @DisplayName("Без токена Booking отвечает 401")
  void ping_noToken_returns401() throws Exception {
    // given — запрос без заголовка Authorization

    // when
    ResultActions result = mockMvc.perform(get(PING));

    // then
    result.andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("Токен со входа принимается самим Booking: dev-пара и public.pem согласованы")
  void ping_tokenFromLogin_returns200() throws Exception {
    // given
    String token = login();

    // when
    ResultActions result =
        mockMvc.perform(get(PING).header(HttpHeaders.AUTHORIZATION, bearer(token)));

    // then
    result.andExpect(status().isOk());
  }

  @Test
  @DisplayName("Токен с изменённым символом подписи — 401")
  void ping_tamperedSignature_returns401() throws Exception {
    // given
    String token = tamperSignature(login());

    // when
    ResultActions result =
        mockMvc.perform(get(PING).header(HttpHeaders.AUTHORIZATION, bearer(token)));

    // then
    result.andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("Токен с чужим iss, подписанный тем же dev-ключом, — 401")
  void ping_foreignIssuer_returns401() throws Exception {
    // given
    String token = signWithIssuer("evil-service");

    // when
    ResultActions result =
        mockMvc.perform(get(PING).header(HttpHeaders.AUTHORIZATION, bearer(token)));

    // then
    result.andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("Post-processor jwt() проходит фильтр Resource Server")
  void ping_mockJwt_returns200() throws Exception {
    // given — аутентификация подставляется post-processor'ом jwt()

    // when
    ResultActions result = mockMvc.perform(get(PING).with(jwt()));

    // then
    result.andExpect(status().isOk());
  }

  private String login() throws Exception {
    String response =
        mockMvc
            .perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"username\":\"spike-user\",\"password\":\"spike\"}"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(response, "$.accessToken");
  }

  private String signWithIssuer(String issuer) {
    Instant now = Instant.now();
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer(issuer)
            .subject("spike-user")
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
