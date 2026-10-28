package ru.mifi.hotelbooking.booking.exception;

import java.util.List;
import lombok.Getter;

/**
 * 4xx от Hotel, кроме 409: повтор не поможет, и это не сбой Hotel — не ретраится и не открывает
 * breaker. {@code 404 ROOM_NOT_FOUND} доходит до клиента как есть; 401/403 и прочее — ошибка
 * конфигурации Booking, клиенту 500 {@code INTERNAL_ERROR}. 400 на recommend — ошибка параметров
 * клиента: доходит до него с кодом и {@code fieldErrors} Hotel.
 */
@Getter
public class HotelClientException extends DomainException {

  private final int hotelStatus;
  private final List<FieldErrorDto> fieldErrors;

  public HotelClientException(ErrorCode code, int hotelStatus, String message) {
    this(code, hotelStatus, message, null);
  }

  public HotelClientException(
      ErrorCode code, int hotelStatus, String message, List<FieldErrorDto> fieldErrors) {
    super(code, message);
    this.hotelStatus = hotelStatus;
    this.fieldErrors = fieldErrors;
  }
}
