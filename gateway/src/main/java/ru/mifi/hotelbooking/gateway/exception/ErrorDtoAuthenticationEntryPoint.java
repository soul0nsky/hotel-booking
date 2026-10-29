package ru.mifi.hotelbooking.gateway.exception;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 401 в формате {@link ErrorDto}. Причину отказа декодера (подпись, срок, iss) наружу не отдаём:
 * клиенту достаточно знать, что токен не принят.
 */
@Component
public class ErrorDtoAuthenticationEntryPoint implements ServerAuthenticationEntryPoint {

  private final ErrorResponseWriter errorResponseWriter;

  public ErrorDtoAuthenticationEntryPoint(ErrorResponseWriter errorResponseWriter) {
    this.errorResponseWriter = errorResponseWriter;
  }

  @Override
  public Mono<Void> commence(ServerWebExchange exchange, AuthenticationException exception) {
    exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
    String message =
        exception instanceof OAuth2AuthenticationException
            ? "Invalid or expired token"
            : "Authentication required";
    return errorResponseWriter.write(
        exchange, HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, message);
  }
}
