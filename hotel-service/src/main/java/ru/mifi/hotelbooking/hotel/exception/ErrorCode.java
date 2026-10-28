package ru.mifi.hotelbooking.hotel.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** Коды ошибок Hotel из contracts/errors.md; новые — только через правку контракта. */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {
  VALIDATION_FAILED(HttpStatus.BAD_REQUEST),
  BAD_REQUEST(HttpStatus.BAD_REQUEST),
  UNAUTHORIZED(HttpStatus.UNAUTHORIZED),
  FORBIDDEN(HttpStatus.FORBIDDEN),
  NOT_FOUND(HttpStatus.NOT_FOUND),
  METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED),
  UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE),
  HOTEL_NOT_FOUND(HttpStatus.NOT_FOUND),
  ROOM_NOT_FOUND(HttpStatus.NOT_FOUND),
  ROOM_NUMBER_TAKEN(HttpStatus.CONFLICT),
  ROOM_ALREADY_BOOKED(HttpStatus.CONFLICT),
  ROOM_UNAVAILABLE(HttpStatus.CONFLICT),
  RESERVATION_RELEASED(HttpStatus.CONFLICT),
  HOTEL_HAS_ACTIVE_RESERVATIONS(HttpStatus.CONFLICT),
  ROOM_HAS_ACTIVE_RESERVATIONS(HttpStatus.CONFLICT),
  ROOM_BUSY(HttpStatus.SERVICE_UNAVAILABLE),
  INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

  private final HttpStatus status;
}
