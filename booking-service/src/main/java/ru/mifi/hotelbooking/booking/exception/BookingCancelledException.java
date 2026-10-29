package ru.mifi.hotelbooking.booking.exception;

import lombok.Getter;

/**
 * Сага завершилась отменой: бронь осталась в истории со статусом CANCELLED, код ответа клиенту — по
 * таблицам docs/saga.md §«Исходы POST /api/bookings» и §«Автоподбор». Сообщение несёт id брони — по
 * нему клиент найдёт её в {@code GET /api/bookings}.
 */
@Getter
public class BookingCancelledException extends DomainException {

  private final long bookingId;

  private BookingCancelledException(ErrorCode code, long bookingId, String message) {
    super(code, message);
    this.bookingId = bookingId;
  }

  public static BookingCancelledException of(ErrorCode code, long bookingId, String reason) {
    if (code == ErrorCode.INTERNAL_ERROR) {
      return new BookingCancelledException(code, bookingId, ErrorDtos.UNEXPECTED);
    }
    return new BookingCancelledException(
        code, bookingId, "Booking " + bookingId + " cancelled: " + reason);
  }
}
