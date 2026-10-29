package ru.mifi.hotelbooking.booking.exception;

/**
 * Hotel не ответил по существу: 5xx (в т.ч. 503 {@code ROOM_BUSY}), тайм-аут, нет соединения или
 * живого инстанса. Единственное исключение, которое ретраится и считается сбоем breaker (ADR-005).
 */
public class HotelUnavailableException extends DomainException {

  public static final String MESSAGE = "Hotel service is unavailable";

  public HotelUnavailableException(String message, Throwable cause) {
    super(ErrorCode.HOTEL_UNAVAILABLE, message);
    initCause(cause);
  }
}
