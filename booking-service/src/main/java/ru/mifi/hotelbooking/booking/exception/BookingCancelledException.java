package ru.mifi.hotelbooking.booking.exception;

import lombok.Getter;

/**
 * Сага завершилась отменой: бронь осталась в истории со статусом CANCELLED, клиент получает код по
 * таблице api-booking.md §«Ручной выбор» / §«Автоподбор». Сообщение несёт id брони — по нему клиент
 * найдёт её в {@code GET /api/bookings}.
 */
@Getter
public class BookingCancelledException extends DomainException {

  /** Для 500: errors.md запрещает отдавать клиенту что-либо, кроме {@code Unexpected error}. */
  static final String UNEXPECTED = "Unexpected error";

  private final long bookingId;

  private BookingCancelledException(ErrorCode code, long bookingId, String message) {
    super(code, message);
    this.bookingId = bookingId;
  }

  public static BookingCancelledException of(ErrorCode code, long bookingId, String reason) {
    if (code == ErrorCode.INTERNAL_ERROR) {
      return new BookingCancelledException(code, bookingId, UNEXPECTED);
    }
    return new BookingCancelledException(
        code, bookingId, "Booking " + bookingId + " cancelled: " + reason);
  }
}
