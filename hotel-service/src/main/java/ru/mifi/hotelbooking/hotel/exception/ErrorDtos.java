package ru.mifi.hotelbooking.hotel.exception;

import java.time.Clock;
import java.util.List;
import org.slf4j.MDC;

/** Единственное место, где собирается {@link ErrorDto}: время, статус и {@code traceId} из MDC. */
public final class ErrorDtos {

  public static final String UNEXPECTED = "Unexpected error";

  private static final String TRACE_ID = "traceId";

  private ErrorDtos() {}

  public static ErrorDto of(
      Clock clock, ErrorCode code, String message, String path, List<FieldErrorDto> fieldErrors) {
    return of(clock, code.getStatus().value(), code, message, path, fieldErrors);
  }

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
