package ru.mifi.hotelbooking.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import ru.mifi.hotelbooking.gateway.support.TestJwtKeys;

/**
 * Что Gateway передаёт сервису в X-Forwarded-*: настоящий HTTP до заглушки Hotel. Заглушка — {@code
 * HttpServer} из JDK (WireMock в модуле нет), адрес отдаёт SimpleDiscoveryClient вместо Eureka.
 */
// тайм-аут — как в ApiDocsAggregationTest: первый запрос в свежем контексте идёт по холодному пути
@AutoConfigureWebTestClient(timeout = "30s")
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "eureka.client.enabled=false")
@ActiveProfiles("test")
class ForwardedHeadersTest {

  private static final AtomicReference<RecordedRequest> LAST_REQUEST = new AtomicReference<>();
  private static final HttpServer HOTEL_STUB = startHotelStub();

  @LocalServerPort private int port;

  @Autowired private WebTestClient webTestClient;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.security.oauth2.resourceserver.jwt.public-key-location",
        TestJwtKeys::publicKeyLocation);
    registry.add(
        "spring.cloud.discovery.client.simple.instances.hotel-service[0].uri",
        () -> "http://localhost:" + HOTEL_STUB.getAddress().getPort());
  }

  @AfterAll
  static void stopHotelStub() {
    HOTEL_STUB.stop(0);
  }

  @BeforeEach
  void clearRecordedRequest() {
    LAST_REQUEST.set(null);
  }

  @Test
  @DisplayName("Маршрут документации: сервис получает X-Forwarded-Host/-Proto/-Port без -Prefix")
  void get_hotelApiDocs_forwardsHostProtoPortWithoutPrefix() {
    // given
    URI uri = uri("/hotel-service/v3/api-docs");

    // when
    WebTestClient.ResponseSpec response = webTestClient.get().uri(uri).exchange();

    // then
    response.expectStatus().isOk();
    RecordedRequest request = LAST_REQUEST.get();
    assertThat(request.path()).isEqualTo("/v3/api-docs");
    assertThat(request.headers().getFirst("X-Forwarded-Host")).isEqualTo("localhost:" + port);
    assertThat(request.headers().getFirst("X-Forwarded-Proto")).isEqualTo("http");
    assertThat(request.headers().getFirst("X-Forwarded-Port")).isEqualTo(String.valueOf(port));
    assertThat(request.headers().containsKey("X-Forwarded-Prefix")).isFalse();
  }

  @Test
  @DisplayName("API-маршрут: сервис получает X-Forwarded-Host Gateway — Location 201 на Gateway")
  void get_hotelApi_forwardsGatewayHost() {
    // given
    String token = TestJwtKeys.token(TestJwtKeys.ISSUER, "USER");

    // when
    WebTestClient.ResponseSpec response =
        webTestClient.get().uri(uri("/api/hotels")).headers(h -> h.setBearerAuth(token)).exchange();

    // then
    response.expectStatus().isOk();
    RecordedRequest request = LAST_REQUEST.get();
    assertThat(request.path()).isEqualTo("/api/hotels");
    assertThat(request.headers().getFirst("X-Forwarded-Host")).isEqualTo("localhost:" + port);
    assertThat(request.headers().getFirst("X-Forwarded-Proto")).isEqualTo("http");
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }

  private static HttpServer startHotelStub() {
    try {
      HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
      server.createContext("/", ForwardedHeadersTest::recordAndAnswer);
      server.start();
      return server;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void recordAndAnswer(HttpExchange exchange) throws IOException {
    LAST_REQUEST.set(
        new RecordedRequest(exchange.getRequestURI().getPath(), exchange.getRequestHeaders()));
    byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(200, body.length);
    try (OutputStream out = exchange.getResponseBody()) {
      out.write(body);
    }
  }

  private record RecordedRequest(String path, Headers headers) {}
}
