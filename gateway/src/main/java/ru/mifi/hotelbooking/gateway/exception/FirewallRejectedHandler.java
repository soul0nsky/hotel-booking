package ru.mifi.hotelbooking.gateway.exception;

import org.springframework.http.HttpStatus;
import org.springframework.security.web.server.firewall.ServerExchangeRejectedException;
import org.springframework.security.web.server.firewall.ServerExchangeRejectedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Запрос, отвергнутый StrictServerWebExchangeFirewall (например, {@code //} в пути), получает 400
 * {@link ErrorDto} вместо пустого ответа. WebFluxSecurityConfiguration берёт единственный бин этого
 * типа в WebFilterChainProxy.
 */
@Component
public class FirewallRejectedHandler implements ServerExchangeRejectedHandler {

  private final ErrorResponseWriter errorResponseWriter;

  public FirewallRejectedHandler(ErrorResponseWriter errorResponseWriter) {
    this.errorResponseWriter = errorResponseWriter;
  }

  @Override
  public Mono<Void> handle(ServerWebExchange exchange, ServerExchangeRejectedException rejected) {
    return errorResponseWriter.write(
        exchange, HttpStatus.BAD_REQUEST, ErrorCode.BAD_REQUEST, "Request was rejected");
  }
}
