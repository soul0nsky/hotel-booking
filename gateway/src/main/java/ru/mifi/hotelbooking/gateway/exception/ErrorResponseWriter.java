package ru.mifi.hotelbooking.gateway.exception;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import ru.mifi.hotelbooking.gateway.filter.TraceIdWebFilter;

/**
 * Пишет {@link ErrorDto} в ответ. Общий для Security-обработчиков, firewall и {@code
 * ErrorWebExceptionHandler}: они срабатывают в разных местах цепочки, а формат должен быть один.
 */
@Component
public class ErrorResponseWriter {

  private final ObjectMapper objectMapper;
  private final Clock clock;

  public ErrorResponseWriter(ObjectMapper objectMapper, Clock clock) {
    this.objectMapper = objectMapper;
    this.clock = clock;
  }

  public Mono<Void> write(
      ServerWebExchange exchange, HttpStatus status, ErrorCode code, String message) {
    ErrorDto body =
        new ErrorDto(
            Instant.now(clock),
            status.value(),
            code.name(),
            message,
            exchange.getRequest().getPath().value(),
            exchange.getAttribute(TraceIdWebFilter.TRACE_ID_ATTRIBUTE),
            null);
    ServerHttpResponse response = exchange.getResponse();
    response.setStatusCode(status);
    response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
    return Mono.fromCallable(() -> toBuffer(response, body))
        .flatMap(buffer -> response.writeWith(Mono.just(buffer)));
  }

  private DataBuffer toBuffer(ServerHttpResponse response, ErrorDto body)
      throws JsonProcessingException {
    return response.bufferFactory().wrap(objectMapper.writeValueAsBytes(body));
  }
}
