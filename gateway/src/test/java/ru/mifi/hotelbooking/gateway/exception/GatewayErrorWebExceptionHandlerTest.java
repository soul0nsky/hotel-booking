package ru.mifi.hotelbooking.gateway.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.net.ConnectException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import ru.mifi.hotelbooking.gateway.filter.TraceIdWebFilter;

class GatewayErrorWebExceptionHandlerTest {

  private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
  private static final Instant NOW = Instant.parse("2026-11-01T09:00:00Z");

  private final ErrorResponseWriter writer =
      new ErrorResponseWriter(objectMapper, Clock.fixed(NOW, ZoneOffset.UTC));
  private final GatewayErrorWebExceptionHandler handler =
      new GatewayErrorWebExceptionHandler(writer);

  @Test
  @DisplayName("Непредусмотренное исключение — 500 INTERNAL_ERROR без деталей исключения")
  void handle_unexpectedException_returns500WithoutDetails() throws Exception {
    // given
    MockServerWebExchange exchange = exchange("/api/hotels");

    // when
    handler.handle(exchange, new IllegalStateException("secret internals")).block();

    // then
    JsonNode body = body(exchange);
    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(body.get("status").asInt()).isEqualTo(500);
    assertThat(body.get("error").asText()).isEqualTo("INTERNAL_ERROR");
    assertThat(body.get("message").asText()).isEqualTo("Unexpected error");
    assertThat(body.get("traceId").asText()).isEqualTo("abc123");
  }

  @Test
  @DisplayName("Время в ErrorDto берётся из Clock")
  void handle_anyException_timestampComesFromClock() throws Exception {
    // given
    MockServerWebExchange exchange = exchange("/api/hotels");

    // when
    handler.handle(exchange, new IllegalStateException()).block();

    // then
    ErrorDto body = objectMapper.treeToValue(body(exchange), ErrorDto.class);
    assertThat(body.timestamp()).isEqualTo(NOW);
  }

  @Test
  @DisplayName("Отказ соединения с инстансом — 503 SERVICE_UNAVAILABLE")
  void handle_connectException_returns503() throws Exception {
    // given
    MockServerWebExchange exchange = exchange("/api/hotels");

    // when
    handler.handle(exchange, new ConnectException("Connection refused")).block();

    // then
    JsonNode body = body(exchange);
    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(body.get("error").asText()).isEqualTo("SERVICE_UNAVAILABLE");
  }

  @Test
  @DisplayName("Без трассировки traceId и fieldErrors не сериализуются")
  void handle_noTraceId_omitsNullFields() throws Exception {
    // given
    MockServerWebExchange exchange =
        MockServerWebExchange.from(MockServerHttpRequest.get("/api/hotels?city=x"));

    // when
    handler.handle(exchange, new IllegalStateException()).block();

    // then
    JsonNode body = body(exchange);
    assertThat(body.has("traceId")).isFalse();
    assertThat(body.has("fieldErrors")).isFalse();
    assertThat(body.get("path").asText()).isEqualTo("/api/hotels");
  }

  private static MockServerWebExchange exchange(String path) {
    MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path));
    exchange.getAttributes().put(TraceIdWebFilter.TRACE_ID_ATTRIBUTE, "abc123");
    return exchange;
  }

  private JsonNode body(MockServerWebExchange exchange) throws Exception {
    return objectMapper.readTree(exchange.getResponse().getBodyAsString().block());
  }
}
