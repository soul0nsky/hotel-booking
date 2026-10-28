package ru.mifi.hotelbooking.booking.exception;

import org.springframework.http.HttpStatus;

/** Машинные коды {@link ErrorDto#error()} Booking Service и их HTTP-статусы (errors.md). */
public enum ErrorCode {
  VALIDATION_FAILED(HttpStatus.BAD_REQUEST),
  BAD_REQUEST(HttpStatus.BAD_REQUEST),
  UNAUTHORIZED(HttpStatus.UNAUTHORIZED),
  INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED),
  FORBIDDEN(HttpStatus.FORBIDDEN),
  NOT_FOUND(HttpStatus.NOT_FOUND),
  METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED),
  UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE),
  USER_NOT_FOUND(HttpStatus.NOT_FOUND),
  BOOKING_NOT_FOUND(HttpStatus.NOT_FOUND),
  ROOM_NOT_FOUND(HttpStatus.NOT_FOUND),
  USERNAME_TAKEN(HttpStatus.CONFLICT),
  USER_HAS_BOOKINGS(HttpStatus.CONFLICT),
  ROOM_ALREADY_BOOKED(HttpStatus.CONFLICT),
  ROOM_UNAVAILABLE(HttpStatus.CONFLICT),
  RESERVATION_RELEASED(HttpStatus.CONFLICT),
  NO_ROOMS_AVAILABLE(HttpStatus.CONFLICT),
  BOOKING_IN_PROGRESS(HttpStatus.CONFLICT),
  BOOKING_ALREADY_STARTED(HttpStatus.CONFLICT),
  HOTEL_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
  INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

  private final HttpStatus status;

  ErrorCode(HttpStatus status) {
    this.status = status;
  }

  public HttpStatus status() {
    return status;
  }
}
