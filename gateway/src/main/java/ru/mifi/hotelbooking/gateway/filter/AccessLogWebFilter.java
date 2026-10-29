package ru.mifi.hotelbooking.gateway.filter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Пишет строку access-лога {@code METHOD path -> status} для каждого ответа Gateway, в том числе
 * для 401 от Security. Строка пишется в {@code beforeCommit}, когда статус уже известен, и внутри
 * observation запроса, чтобы в MDC попали traceId и spanId.
 */
@Component
public class AccessLogWebFilter implements WebFilter, Ordered {

  /** Сразу после {@link TraceIdWebFilter} и всё ещё раньше Security (-100), чтобы видеть 401. */
  private static final int ORDER = TraceIdWebFilter.ORDER + 1;

  private static final Logger log = LoggerFactory.getLogger(AccessLogWebFilter.class);

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    return Mono.deferContextual(
        context -> {
          var observation = ObservationScopes.from(context);
          exchange
              .getResponse()
              .beforeCommit(
                  () -> {
                    ObservationScopes.runVoid(observation, () -> logAccess(exchange));
                    return Mono.empty();
                  });
          return chain.filter(exchange);
        });
  }

  @Override
  public int getOrder() {
    return ORDER;
  }

  private static void logAccess(ServerWebExchange exchange) {
    ServerHttpRequest request = exchange.getRequest();
    ServerHttpResponse response = exchange.getResponse();
    log.info(
        "{} {} -> {}",
        request.getMethod().name(),
        request.getPath().value(),
        response.getStatusCode() != null ? response.getStatusCode().value() : null);
  }
}
