package ru.mifi.hotelbooking.booking.exception;

public class NotFoundException extends DomainException {

  public NotFoundException(ErrorCode code, String message) {
    super(code, message);
  }

  public static NotFoundException user(Long id) {
    return new NotFoundException(ErrorCode.USER_NOT_FOUND, "User " + id + " not found");
  }

  /** Одно сообщение и для несуществующей, и для чужой брони: существование не раскрываем. */
  public static NotFoundException booking(Long id) {
    return new NotFoundException(ErrorCode.BOOKING_NOT_FOUND, "Booking " + id + " not found");
  }
}
