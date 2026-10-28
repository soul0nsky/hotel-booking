package ru.mifi.hotelbooking.gateway.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import ru.mifi.hotelbooking.gateway.filter.TraceIdWebFilter;
import ru.mifi.hotelbooking.gateway.support.TestJwtKeys;

// Boot выключает трассировку в тестах; без неё нечего проверять в X-Trace-Id.
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "eureka.client.enabled=false")
@AutoConfigureObservability(metrics = false)
@ActiveProfiles("test")
class GatewayErrorResponseTest {

  @LocalServerPort private int port;

  @Autowired private WebTestClient webTestClient;

  @DynamicPropertySource
  static void jwtProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.security.oauth2.resourceserver.jwt.public-key-location",
        TestJwtKeys::publicKeyLocation);
  }

  @Test
  @DisplayName("Без токена — 401 ErrorDto UNAUTHORIZED, WWW-Authenticate: Bearer и X-Trace-Id")
  void get_noToken_returns401ErrorDtoWithTraceId() {
    // given
    URI uri = uri("/api/hotels");

    // when
    EntityExchangeResult<ErrorDto> result =
        webTestClient
            .get()
            .uri(uri)
            .exchange()
            .expectStatus()
            .isUnauthorized()
            .expectHeader()
            .valueEquals(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
            .expectBody(ErrorDto.class)
            .returnResult();

    // then
    assertErrorDto(result, 401, "UNAUTHORIZED", "/api/hotels");
  }

  @Test
  @DisplayName("Токен с битой подписью — 401 ErrorDto от Resource Server, не пустой ответ")
  void get_tamperedToken_returns401ErrorDto() {
    // given
    String token = TestJwtKeys.withTamperedSignature(userToken());

    // when
    EntityExchangeResult<ErrorDto> result =
        webTestClient
            .get()
            .uri(uri("/api/hotels"))
            .headers(h -> h.setBearerAuth(token))
            .exchange()
            .expectStatus()
            .isUnauthorized()
            .expectHeader()
            .valueEquals(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
            .expectBody(ErrorDto.class)
            .returnResult();

    // then
    assertErrorDto(result, 401, "UNAUTHORIZED", "/api/hotels");
  }

  @Test
  @DisplayName("Путь без маршрута с токеном — 404 ErrorDto NOT_FOUND и X-Trace-Id")
  void get_unknownPathWithToken_returns404ErrorDto() {
    // given
    URI uri = uri("/api/unknown");

    // when
    EntityExchangeResult<ErrorDto> result =
        getWithToken(uri).expectStatus().isNotFound().expectBody(ErrorDto.class).returnResult();

    // then
    assertErrorDto(result, 404, "NOT_FOUND", "/api/unknown");
  }

  @Test
  @DisplayName("INTERNAL-путь Hotel с токеном — 404 ErrorDto NOT_FOUND")
  void post_internalPathWithToken_returns404ErrorDto() {
    // given
    URI uri = uri("/api/rooms/1/release");

    // when
    EntityExchangeResult<ErrorDto> result =
        webTestClient
            .post()
            .uri(uri)
            .headers(h -> h.setBearerAuth(userToken()))
            .exchange()
            .expectStatus()
            .isNotFound()
            .expectBody(ErrorDto.class)
            .returnResult();

    // then
    assertErrorDto(result, 404, "NOT_FOUND", "/api/rooms/1/release");
  }

  @Test
  @DisplayName("Маршрут без инстанса в реестре — 503 ErrorDto SERVICE_UNAVAILABLE")
  void get_routeWithoutInstance_returns503ErrorDto() {
    // given
    URI uri = uri("/api/rooms/1");

    // when
    EntityExchangeResult<ErrorDto> result =
        getWithToken(uri).expectStatus().isEqualTo(503).expectBody(ErrorDto.class).returnResult();

    // then
    assertErrorDto(result, 503, "SERVICE_UNAVAILABLE", "/api/rooms/1");
    assertThat(result.getResponseBody().message()).doesNotContain("hotel-service");
  }

  @Test
  @DisplayName("Двойной слэш отвергает firewall Security — 400 ErrorDto BAD_REQUEST и X-Trace-Id")
  void post_doubleSlashPath_returns400ErrorDto() {
    // given
    URI uri = uri("/api/rooms//1/release");

    // when
    EntityExchangeResult<ErrorDto> result =
        webTestClient
            .post()
            .uri(uri)
            .headers(h -> h.setBearerAuth(userToken()))
            .exchange()
            .expectStatus()
            .isBadRequest()
            .expectBody(ErrorDto.class)
            .returnResult();

    // then
    assertErrorDto(result, 400, "BAD_REQUEST", "/api/rooms//1/release");
  }

  @Test
  @DisplayName("Успешный ответ тоже несёт X-Trace-Id")
  void get_actuatorHealth_hasTraceIdHeader() {
    // given
    URI uri = uri("/actuator/health");

    // when
    WebTestClient.ResponseSpec response = webTestClient.get().uri(uri).exchange();

    // then
    response
        .expectStatus()
        .isOk()
        .expectHeader()
        .valueMatches(TraceIdWebFilter.TRACE_ID_HEADER, "[0-9a-f]{16,32}");
  }

  private void assertErrorDto(
      EntityExchangeResult<ErrorDto> result, int status, String error, String path) {
    String traceId = result.getResponseHeaders().getFirst(TraceIdWebFilter.TRACE_ID_HEADER);
    ErrorDto body = result.getResponseBody();
    assertThat(result.getResponseHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
    assertThat(traceId).matches("[0-9a-f]{16,32}");
    assertThat(body).isNotNull();
    assertThat(body.status()).isEqualTo(status);
    assertThat(body.error()).isEqualTo(error);
    assertThat(body.path()).isEqualTo(path);
    assertThat(body.message()).isNotBlank();
    assertThat(body.timestamp()).isNotNull();
    assertThat(body.traceId()).isEqualTo(traceId);
    assertThat(body.fieldErrors()).isNull();
  }

  private WebTestClient.ResponseSpec getWithToken(URI uri) {
    return webTestClient.get().uri(uri).headers(h -> h.setBearerAuth(userToken())).exchange();
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }

  private static String userToken() {
    return TestJwtKeys.token(TestJwtKeys.ISSUER, "USER");
  }
}
