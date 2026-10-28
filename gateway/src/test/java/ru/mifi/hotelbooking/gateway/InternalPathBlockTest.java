package ru.mifi.hotelbooking.gateway;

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

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "eureka.client.enabled=false")
@ActiveProfiles("test")
class InternalPathBlockTest {

  @LocalServerPort private int port;

  @Autowired private WebTestClient webTestClient;

  @DynamicPropertySource
  static void jwtProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.security.oauth2.resourceserver.jwt.public-key-location",
        TestJwtKeys::publicKeyLocation);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/api/rooms/1/release",
        "/api/rooms/1/release/",
        "/api/rooms/1/RELEASE",
        "/api/rooms/1/confirm-availability"
      })
  @DisplayName("INTERNAL-путь Hotel с валидным токеном снаружи не существует при любом написании")
  void post_internalPathVariantWithToken_returns404(String path) {
    // given
    URI uri = uri(path);

    // when
    WebTestClient.ResponseSpec response =
        webTestClient.post().uri(uri).headers(h -> h.setBearerAuth(userToken())).exchange();

    // then
    response.expectStatus().isNotFound();
  }

  // StrictServerWebExchangeFirewall Spring Security отбрасывает "//" до любых фильтров Gateway:
  // путь всё равно не доходит до Hotel, только ответ 400, а не 404. Ослаблять firewall ради
  // единообразия кода ответа нет смысла.
  @Test
  @DisplayName("INTERNAL-путь с двойным слэшем отбрасывает firewall Security — 400")
  void post_internalPathWithDoubleSlash_rejectedByFirewall() {
    // given
    URI uri = uri("/api/rooms//1/release");

    // when
    WebTestClient.ResponseSpec response =
        webTestClient.post().uri(uri).headers(h -> h.setBearerAuth(userToken())).exchange();

    // then
    response.expectStatus().isBadRequest();
  }

  // Security (WebFilter) срабатывает раньше InternalPathBlockFilter (GlobalFilter), поэтому
  // без токена клиент не узнаёт даже то, что пути нет.
  @Test
  @DisplayName("INTERNAL-путь Hotel без токена — 401 раньше блока INTERNAL")
  void post_internalPathWithoutToken_returns401() {
    // given
    URI uri = uri("/api/rooms/1/release");

    // when
    WebTestClient.ResponseSpec response = webTestClient.post().uri(uri).exchange();

    // then
    response.expectStatus().isUnauthorized();
  }

  // Контроль: без блока тот же маршрут доходит до lb:// и даёт 503 (инстансов нет),
  // значит 404 выше выдаёт именно фильтр, а не отсутствие маршрута.
  @Test
  @DisplayName("Публичный путь номеров с токеном уходит в lb://hotel-service (без инстансов — 503)")
  void get_publicRoomPathWithToken_routedToLoadBalancer() {
    // given
    URI uri = uri("/api/rooms/1");

    // when
    WebTestClient.ResponseSpec response =
        webTestClient.get().uri(uri).headers(h -> h.setBearerAuth(userToken())).exchange();

    // then
    response.expectStatus().isEqualTo(503);
  }

  @Test
  @DisplayName("Путь броней с токеном уходит в lb://booking-service (без инстансов — 503)")
  void get_bookingPathWithToken_routedToLoadBalancer() {
    // given
    URI uri = uri("/api/bookings/ping");

    // when
    WebTestClient.ResponseSpec response =
        webTestClient.get().uri(uri).headers(h -> h.setBearerAuth(userToken())).exchange();

    // then
    response.expectStatus().isEqualTo(503);
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }

  private static String userToken() {
    return TestJwtKeys.token(TestJwtKeys.ISSUER, "USER");
  }
}
