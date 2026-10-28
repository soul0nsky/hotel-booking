package ru.mifi.hotelbooking.booking.exception;

import lombok.Getter;

/**
 * 4xx от Hotel, кроме 409: повтор не поможет, и это не сбой Hotel — не ретраится и не открывает
 * breaker. {@code 404 ROOM_NOT_FOUND} доходит до клиента как есть; 401/403 и прочее — ошибка
 * конфигурации Booking, клиенту 500 {@code INTERNAL_ERROR}.
 */
@Getter
public class HotelClientException extends DomainException {

  private final int hotelStatus;

  public HotelClientException(ErrorCode code, int hotelStatus, String message) {
    super(code, message);
    this.hotelStatus = hotelStatus;
  }
}
