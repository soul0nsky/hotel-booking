package ru.mifi.hotelbooking.gateway.config;

import java.net.URI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import ru.mifi.hotelbooking.gateway.support.TestJwtKeys;

// Первый запрос в свежем контексте идёт по холодному пути (загрузка классов и JIT Security/JWT,
// трассировки, клиента reactor-netty): ~1 с на 4 ядрах, ~2 с на одном, остальные ≤ 0,2 с. Под
// нагрузкой (параллельные сборки на той же машине) в 5 с WebTestClient по умолчанию не укладывались
// уже все запросы класса, а не только первый, и тесты падали «Timeout on blocking read». Причина —
// нехватка CPU, а не код. Ждём не дольше 30 с — зависание всё равно будет видно.
@AutoConfigureWebTestClient(timeout = "30s")
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "eureka.client.enabled=false")
@ActiveProfiles("test")
class ApiDocsAggregationTest {

  @LocalServerPort private int port;

  @Autowired private WebTestClient webTestClient;

  @DynamicPropertySource
  static void jwtProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.security.oauth2.resourceserver.jwt.public-key-location",
        TestJwtKeys::publicKeyLocation);
  }

  @Test
  @DisplayName("/swagger-ui.html без токена открыт — редирект на страницу Swagger UI, не 401")
  void get_swaggerUiHtmlWithoutToken_redirects() {
    // given
    URI uri = uri("/swagger-ui.html");

    // when
    WebTestClient.ResponseSpec response = webTestClient.get().uri(uri).exchange();

    // then
    response
        .expectStatus()
        .is3xxRedirection()
        .expectHeader()
        .valueMatches(HttpHeaders.LOCATION, ".*/swagger-ui/index\\.html");
  }

  @Test
  @DisplayName("Страница Swagger UI отдаётся без токена")
  void get_swaggerUiIndexWithoutToken_returns200() {
    // given
    URI uri = uri("/swagger-ui/index.html");

    // when
    WebTestClient.ResponseSpec response = webTestClient.get().uri(uri).exchange();

    // then
    response.expectStatus().isOk();
  }

  @Test
  @DisplayName("swagger-config перечисляет спецификации Hotel и Booking через Gateway")
  void get_swaggerConfigWithoutToken_listsBothServices() {
    // given
    URI uri = uri("/v3/api-docs/swagger-config");

    // when
    WebTestClient.ResponseSpec response = webTestClient.get().uri(uri).exchange();

    // then
    response
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.urls[?(@.name == 'hotel-service')].url")
        .isEqualTo("/hotel-service/v3/api-docs")
        .jsonPath("$.urls[?(@.name == 'booking-service')].url")
        .isEqualTo("/booking-service/v3/api-docs");
  }

  // Сервисов в тесте нет: 503 от lb:// значит «Security пропустила, маршрут найден».
  @Test
  @DisplayName("/hotel-service/v3/api-docs без токена уходит на lb://hotel-service, не 401")
  void get_hotelApiDocsWithoutToken_routedToLoadBalancer() {
    // given
    URI uri = uri("/hotel-service/v3/api-docs");

    // when
    WebTestClient.ResponseSpec response = webTestClient.get().uri(uri).exchange();

    // then
    response.expectStatus().isEqualTo(503);
  }

  @Test
  @DisplayName("/booking-service/v3/api-docs без токена уходит на lb://booking-service, не 401")
  void get_bookingApiDocsWithoutToken_routedToLoadBalancer() {
    // given
    URI uri = uri("/booking-service/v3/api-docs");

    // when
    WebTestClient.ResponseSpec response = webTestClient.get().uri(uri).exchange();

    // then
    response.expectStatus().isEqualTo(503);
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }
}
