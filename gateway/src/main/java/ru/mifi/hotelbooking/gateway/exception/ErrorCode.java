package ru.mifi.hotelbooking.gateway.exception;

import org.springframework.http.HttpStatus;

/** Машинные коды ошибок, которые Gateway пишет в {@link ErrorDto#error()}. */
public enum ErrorCode {
  BAD_REQUEST,
  UNAUTHORIZED,
  FORBIDDEN,
  NOT_FOUND,
  METHOD_NOT_ALLOWED,
  UNSUPPORTED_MEDIA_TYPE,
  SERVICE_UNAVAILABLE,
  INTERNAL_ERROR;

  /** Прочие 4xx остаются ошибкой клиента, прочие 5xx — внутренней ошибкой. */
  public static ErrorCode forStatus(HttpStatus status) {
    return switch (status) {
      case BAD_REQUEST -> BAD_REQUEST;
      case UNAUTHORIZED -> UNAUTHORIZED;
      case FORBIDDEN -> FORBIDDEN;
      case NOT_FOUND -> NOT_FOUND;
      case METHOD_NOT_ALLOWED -> METHOD_NOT_ALLOWED;
      case UNSUPPORTED_MEDIA_TYPE -> UNSUPPORTED_MEDIA_TYPE;
      case SERVICE_UNAVAILABLE -> SERVICE_UNAVAILABLE;
      default -> status.is4xxClientError() ? BAD_REQUEST : INTERNAL_ERROR;
    };
  }
}
