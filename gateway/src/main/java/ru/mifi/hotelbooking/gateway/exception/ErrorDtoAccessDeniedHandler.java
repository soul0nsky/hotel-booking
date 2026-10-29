package ru.mifi.hotelbooking.gateway.exception;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** 403 в формате {@link ErrorDto}; сейчас Gateway ролей не проверяет, это страховка формата. */
@Component
public class ErrorDtoAccessDeniedHandler implements ServerAccessDeniedHandler {

  private final ErrorResponseWriter errorResponseWriter;

  public ErrorDtoAccessDeniedHandler(ErrorResponseWriter errorResponseWriter) {
    this.errorResponseWriter = errorResponseWriter;
  }

  @Override
  public Mono<Void> handle(ServerWebExchange exchange, AccessDeniedException denied) {
    return errorResponseWriter.write(
        exchange, HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN, "Access denied");
  }
}
