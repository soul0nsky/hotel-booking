package ru.mifi.hotelbooking.gateway.filter;

import io.micrometer.observation.Observation;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Ставит {@code X-Trace-Id} на каждый ответ Gateway (ADR-008).
 *
 * <p>Именно WebFilter раньше Security, а не GlobalFilter: последний работает только на найденном
 * маршруте, а заголовок нужен и на 401 от Security, и на 404 без маршрута. Заголовок ставится в
 * {@code beforeCommit}, потому что ответ пишут разные участники цепочки (Security, firewall,
 * обработчик ошибок, проксируемый сервис).
 */
@Component
public class TraceIdWebFilter implements WebFilter, Ordered {

  public static final String TRACE_ID_HEADER = "X-Trace-Id";
  public static final String TRACE_ID_ATTRIBUTE = TraceIdWebFilter.class.getName() + ".traceId";

  /**
   * Раньше {@link AccessLogWebFilter} и WebFilterChainProxy Spring Security, который стоит на -100
   * (WebFluxSecurityConfiguration, не public).
   */
  static final int ORDER = -102;

  private final Tracer tracer;

  public TraceIdWebFilter(Tracer tracer) {
    this.tracer = tracer;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    return Mono.deferContextual(
        context -> {
          Observation observation = ObservationScopes.from(context);
          String traceId = ObservationScopes.run(observation, this::currentTraceId);
          if (traceId != null) {
            exchange.getAttributes().put(TRACE_ID_ATTRIBUTE, traceId);
            exchange
                .getResponse()
                .beforeCommit(
                    () -> {
                      exchange.getResponse().getHeaders().set(TRACE_ID_HEADER, traceId);
                      return Mono.empty();
                    });
          }
          return chain.filter(exchange);
        });
  }

  @Override
  public int getOrder() {
    return ORDER;
  }

  private String currentTraceId() {
    Span span = tracer.currentSpan();
    if (span == null) {
      return null;
    }
    String traceId = span.context().traceId();
    return traceId == null || traceId.isEmpty() ? null : traceId;
  }
}
