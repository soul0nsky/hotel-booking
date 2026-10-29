package ru.mifi.hotelbooking.booking.exception;

import java.time.Clock;
import java.util.List;
import org.slf4j.MDC;

/** Единая сборка {@link ErrorDto} для advice контроллеров и обработчиков безопасности. */
public final class ErrorDtos {

  public static final String TRACE_ID = "traceId";
  public static final String UNEXPECTED = "Unexpected error";

  private ErrorDtos() {}

  public static ErrorDto of(
      Clock clock, ErrorCode code, String message, String path, List<FieldErrorDto> fieldErrors) {
    return of(clock, code.status().value(), code, message, path, fieldErrors);
  }

  /** Явный {@code status} нужен для стандартных исключений MVC, чей статус задаёт Spring. */
  public static ErrorDto of(
      Clock clock,
      int status,
      ErrorCode code,
      String message,
      String path,
      List<FieldErrorDto> fieldErrors) {
    return new ErrorDto(
        clock.instant(), status, code.name(), message, path, MDC.get(TRACE_ID), fieldErrors);
  }
}
