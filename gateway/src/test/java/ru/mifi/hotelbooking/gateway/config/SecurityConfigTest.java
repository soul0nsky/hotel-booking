package ru.mifi.hotelbooking.gateway.config;

import java.net.URI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import ru.mifi.hotelbooking.gateway.support.TestJwtKeys;

// Сервисов в тесте нет: 503 от lb:// означает «Security пропустила, запрос ушёл на маршрут».
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class SecurityConfigTest {

  @LocalServerPort private int port;

  @Autowired private WebTestClient webTestClient;

  @DynamicPropertySource
  static void jwtProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.security.oauth2.resourceserver.jwt.public-key-location",
        TestJwtKeys::publicKeyLocation);
  }

  @Test
  @DisplayName("Без токена Gateway отвечает 401 и не проксирует запрос")
  void get_noToken_returns401() {
    // given
    URI uri = uri("/api/hotels/ping");

    // when
    WebTestClient.ResponseSpec response = webTestClient.get().uri(uri).exchange();

    // then
    response.expectStatus().isUnauthorized();
  }

  @Test
  @DisplayName("Валидный токен пропускается на маршрут")
  void get_validToken_routedToLoadBalancer() {
    // given
    String token = TestJwtKeys.token(TestJwtKeys.ISSUER, "USER");

    // when
    WebTestClient.ResponseSpec response = getWithToken("/api/hotels/ping", token);

    // then
    response.expectStatus().isEqualTo(503);
  }

  @Test
  @DisplayName("Токен с изменённым символом подписи — 401")
  void get_tamperedSignature_returns401() {
    // given
    String token = TestJwtKeys.withTamperedSignature(TestJwtKeys.token(TestJwtKeys.ISSUER, "USER"));

    // when
    WebTestClient.ResponseSpec response = getWithToken("/api/hotels/ping", token);

    // then
    response.expectStatus().isUnauthorized();
  }

  @Test
  @DisplayName("Токен с чужим iss, подписанный тем же ключом, — 401")
  void get_foreignIssuer_returns401() {
    // given
    String token = TestJwtKeys.token("evil-service", "USER");

    // when
    WebTestClient.ResponseSpec response = getWithToken("/api/hotels/ping", token);

    // then
    response.expectStatus().isUnauthorized();
  }

  @ParameterizedTest
  @ValueSource(strings = {"/api/auth/register", "/api/auth/login"})
  @DisplayName("Регистрация и вход открыты без токена и уходят в lb://booking-service")
  void postAuth_noToken_routedToLoadBalancer(String path) {
    // given
    URI uri = uri(path);

    // when
    WebTestClient.ResponseSpec response = webTestClient.post().uri(uri).exchange();

    // then
    response.expectStatus().isEqualTo(503);
  }

  @Test
  @DisplayName("Прочие пути /api/auth без токена — 401, открыты только регистрация и вход")
  void postOtherAuthPath_noToken_returns401() {
    // given
    URI uri = uri("/api/auth/refresh");

    // when
    WebTestClient.ResponseSpec response = webTestClient.post().uri(uri).exchange();

    // then
    response.expectStatus().isUnauthorized();
  }

  // оба пути должны не только пропускаться Security, но и отвечать
  @ParameterizedTest
  @ValueSource(strings = {"/actuator/health", "/actuator/info"})
  @DisplayName("Открытые пути actuator отвечают без токена — 200")
  void get_openActuatorPathWithoutToken_returns200(String path) {
    // given
    URI uri = uri(path);

    // when
    WebTestClient.ResponseSpec response = webTestClient.get().uri(uri).exchange();

    // then
    response.expectStatus().isOk();
  }

  private WebTestClient.ResponseSpec getWithToken(String path, String token) {
    return webTestClient.get().uri(uri(path)).headers(h -> h.setBearerAuth(token)).exchange();
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }
}
