package ru.mifi.hotelbooking.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import ru.mifi.hotelbooking.gateway.support.TestJwtKeys;

@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "eureka.client.enabled=false")
@ActiveProfiles("test")
class AccessLogWebFilterTest {

  @LocalServerPort private int port;

  @Autowired private WebTestClient webTestClient;

  @DynamicPropertySource
  static void jwtProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.security.oauth2.resourceserver.jwt.public-key-location",
        TestJwtKeys::publicKeyLocation);
  }

  @Test
  @DisplayName("Запрос без маршрута с токеном — в логе строка «GET /nope -> 404»")
  void get_unknownPathWithToken_logsAccessLineWith404(CapturedOutput output) {
    // given
    URI uri = uri("/nope");
    String token = TestJwtKeys.token(TestJwtKeys.ISSUER, "USER");

    // when
    WebTestClient.ResponseSpec response =
        webTestClient.get().uri(uri).headers(h -> h.setBearerAuth(token)).exchange();

    // then
    response.expectStatus().isNotFound();
    assertThat(output.getAll()).containsPattern("(?m)GET /nope -> 404$");
  }

  @Test
  @DisplayName("Отказ Security без токена — в логе строка «GET /nope -> 401»")
  void get_unknownPathWithoutToken_logsAccessLineWith401(CapturedOutput output) {
    // given
    URI uri = uri("/nope");

    // when
    WebTestClient.ResponseSpec response = webTestClient.get().uri(uri).exchange();

    // then
    response.expectStatus().isUnauthorized();
    assertThat(output.getAll()).containsPattern("(?m)GET /nope -> 401$");
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }
}
