package ru.mifi.hotelbooking.gateway.exception;

import java.net.ConnectException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Ошибки маршрутизации Gateway в {@link ErrorDto}: 404 без маршрута и от блока INTERNAL, 503 без
 * инстанса в Eureka, 500 на всё прочее. Порядок -2 — раньше DefaultErrorWebExceptionHandler (-1),
 * иначе клиент получит whitelabel-JSON Boot.
 */
@Component
@Order(-2)
public class GatewayErrorWebExceptionHandler implements ErrorWebExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(GatewayErrorWebExceptionHandler.class);

  private final ErrorResponseWriter errorResponseWriter;

  public GatewayErrorWebExceptionHandler(ErrorResponseWriter errorResponseWriter) {
    this.errorResponseWriter = errorResponseWriter;
  }

  @Override
  public Mono<Void> handle(ServerWebExchange exchange, Throwable exception) {
    if (exchange.getResponse().isCommitted()) {
      return Mono.error(exception);
    }
    HttpStatus status = resolveStatus(exception);
    if (exception instanceof ResponseStatusException statusException) {
      exchange.getResponse().getHeaders().addAll(statusException.getHeaders());
    }
    logError(exchange, status, exception);
    return errorResponseWriter.write(exchange, status, errorCode(status), message(status));
  }

  // ConnectException — инстанс в реестре есть, но не принимает соединения: для клиента это то же
  // «нет живого инстанса», что и пустой список из Eureka.
  private static HttpStatus resolveStatus(Throwable exception) {
    if (exception instanceof ResponseStatusException statusException) {
      HttpStatus status = HttpStatus.resolve(statusException.getStatusCode().value());
      return status != null ? status : HttpStatus.INTERNAL_SERVER_ERROR;
    }
    if (NestedExceptionUtils.getMostSpecificCause(exception) instanceof ConnectException) {
      return HttpStatus.SERVICE_UNAVAILABLE;
    }
    return HttpStatus.INTERNAL_SERVER_ERROR;
  }

  // Контракт не знает кодов для прочих статусов: 4xx остаётся ошибкой клиента, 5xx — внутренней.
  private static String errorCode(HttpStatus status) {
    return switch (status) {
      case BAD_REQUEST -> "BAD_REQUEST";
      case UNAUTHORIZED -> "UNAUTHORIZED";
      case FORBIDDEN -> "FORBIDDEN";
      case NOT_FOUND -> "NOT_FOUND";
      case METHOD_NOT_ALLOWED -> "METHOD_NOT_ALLOWED";
      case UNSUPPORTED_MEDIA_TYPE -> "UNSUPPORTED_MEDIA_TYPE";
      case SERVICE_UNAVAILABLE -> "SERVICE_UNAVAILABLE";
      default -> status.is4xxClientError() ? "BAD_REQUEST" : "INTERNAL_ERROR";
    };
  }

  private static String message(HttpStatus status) {
    return switch (status) {
      case NOT_FOUND -> "Resource not found";
      case SERVICE_UNAVAILABLE -> "Service temporarily unavailable";
      case INTERNAL_SERVER_ERROR -> "Unexpected error";
      default -> status.is5xxServerError() ? "Unexpected error" : status.getReasonPhrase();
    };
  }

  private static void logError(ServerWebExchange exchange, HttpStatus status, Throwable exception) {
    String method = exchange.getRequest().getMethod().name();
    String path = exchange.getRequest().getPath().value();
    if (status == HttpStatus.SERVICE_UNAVAILABLE) {
      log.warn("{} {} -> 503: {}", method, path, exception.getMessage());
    } else if (status.is5xxServerError()) {
      log.error("{} {} -> {}: unexpected error", method, path, status.value(), exception);
    } else {
      log.debug("{} {} -> {}: {}", method, path, status.value(), exception.getMessage());
    }
  }
}
