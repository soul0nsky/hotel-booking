package ru.mifi.hotelbooking.gateway.filter;

import io.micrometer.observation.Observation;
import io.micrometer.observation.contextpropagation.ObservationThreadLocalAccessor;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import java.util.function.Supplier;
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
 * Ставит {@code X-Trace-Id} на каждый ответ Gateway (security.md, ADR-008).
 *
 * <p>Именно WebFilter раньше Security, а не GlobalFilter: последний работает только на найденном
 * маршруте, а заголовок нужен и на 401 от Security, и на 404 без маршрута. Заголовок ставится в
 * {@code beforeCommit}, потому что ответ пишут разные участники цепочки (Security, firewall,
 * обработчик ошибок, проксируемый сервис). Там же пишется строка access-лога — к этому моменту
 * статус известен, а MDC заполняется из observation HTTP-запроса.
 */
@Component
public class TraceIdWebFilter implements WebFilter, Ordered {

  public static final String TRACE_ID_HEADER = "X-Trace-Id";
  public static final String TRACE_ID_ATTRIBUTE = TraceIdWebFilter.class.getName() + ".traceId";

  /**
   * WebFilterChainProxy Spring Security стоит на -100 (WebFluxSecurityConfiguration, не public).
   */
  private static final int ORDER = -101;

  private static final Logger log = LoggerFactory.getLogger(TraceIdWebFilter.class);

  private final Tracer tracer;

  public TraceIdWebFilter(Tracer tracer) {
    this.tracer = tracer;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    return Mono.deferContextual(
        context -> {
          Observation observation = context.getOrDefault(ObservationThreadLocalAccessor.KEY, null);
          String traceId = withObservationScope(observation, this::currentTraceId);
          if (traceId != null) {
            exchange.getAttributes().put(TRACE_ID_ATTRIBUTE, traceId);
          }
          exchange.getResponse().beforeCommit(() -> onBeforeCommit(exchange, observation, traceId));
          return chain.filter(exchange);
        });
  }

  @Override
  public int getOrder() {
    return ORDER;
  }

  private Mono<Void> onBeforeCommit(
      ServerWebExchange exchange, Observation observation, String traceId) {
    ServerHttpResponse response = exchange.getResponse();
    if (traceId != null) {
      response.getHeaders().set(TRACE_ID_HEADER, traceId);
    }
    ServerHttpRequest request = exchange.getRequest();
    withObservationScope(
        observation,
        () -> {
          log.info(
              "{} {} -> {}",
              request.getMethod().name(),
              request.getPath().value(),
              response.getStatusCode() != null ? response.getStatusCode().value() : null);
          return null;
        });
    return Mono.empty();
  }

  private String currentTraceId() {
    Span span = tracer.currentSpan();
    if (span == null) {
      return null;
    }
    String traceId = span.context().traceId();
    return traceId == null || traceId.isEmpty() ? null : traceId;
  }

  // Открытый scope observation кладёт его span в текущий поток: так работают tracer.currentSpan()
  // и MDC (traceId, spanId), независимо от того, на каком потоке Reactor вызвал колбэк.
  private static <T> T withObservationScope(Observation observation, Supplier<T> action) {
    if (observation == null) {
      return action.get();
    }
    try (Observation.Scope scope = observation.openScope()) {
      return action.get();
    }
  }
}
