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
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "eureka.client.enabled=false")
@ActiveProfiles("test")
class InternalPathBlockTest {

  @LocalServerPort private int port;

  @Autowired private WebTestClient webTestClient;

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/api/rooms/1/release",
        "/api/rooms/1/release/",
        "/api/rooms//1/release",
        "/api/rooms/1/RELEASE",
        "/api/rooms/1/confirm-availability"
      })
  @DisplayName("INTERNAL-путь Hotel снаружи не существует при любом написании")
  void post_internalPathVariant_returns404(String path) {
    // given
    URI uri = URI.create("http://localhost:" + port + path);

    // when
    WebTestClient.ResponseSpec response = webTestClient.post().uri(uri).exchange();

    // then
    response.expectStatus().isNotFound();
  }

  // Контроль: без блока тот же маршрут доходит до lb:// и даёт 503 (инстансов нет),
  // значит 404 выше выдаёт именно фильтр, а не отсутствие маршрута.
  @Test
  @DisplayName("Публичный путь номеров уходит в lb://hotel-service (без инстансов — 503)")
  void get_publicRoomPath_routedToLoadBalancer() {
    // given
    URI uri = URI.create("http://localhost:" + port + "/api/rooms/1");

    // when
    WebTestClient.ResponseSpec response = webTestClient.get().uri(uri).exchange();

    // then
    response.expectStatus().isEqualTo(503);
  }

  @Test
  @DisplayName("Путь броней уходит в lb://booking-service (без инстансов — 503)")
  void get_bookingPath_routedToLoadBalancer() {
    // given
    URI uri = URI.create("http://localhost:" + port + "/api/bookings/ping");

    // when
    WebTestClient.ResponseSpec response = webTestClient.get().uri(uri).exchange();

    // then
    response.expectStatus().isEqualTo(503);
  }
}
