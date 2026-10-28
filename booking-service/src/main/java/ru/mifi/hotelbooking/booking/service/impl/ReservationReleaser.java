package ru.mifi.hotelbooking.booking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import ru.mifi.hotelbooking.booking.client.HotelClientAdapter;
import ru.mifi.hotelbooking.booking.exception.ErrorCode;
import ru.mifi.hotelbooking.booking.exception.HotelClientException;

/**
 * Снятие блокировки в Hotel по общему правилу api-booking.md §«Release»: одно место для саги,
 * отмены пользователем и reaper. Release идемпотентен в Hotel (повтор или «надгробие» — 200),
 * поэтому повторный вызов из reaper безопасен.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReservationReleaser {

  private final HotelClientAdapter hotelClientAdapter;
  private final BookingSteps bookingSteps;

  /**
   * Instance {@code hotelRelease}: только Retry, без breaker — компенсация нужна именно тогда,
   * когда Hotel сбоит. Неуспех не бросается: {@code hotel_released} остаётся {@code false},
   * добирает reaper.
   *
   * @return {@code true}, если {@code hotel_released} выставлен
   */
  public boolean release(long bookingId, Long roomId) {
    if (roomId == null) {
      log.info("booking {} has no room, nothing to release", bookingId);
      bookingSteps.markHotelReleased(bookingId);
      return true;
    }
    try {
      hotelClientAdapter.release(bookingId, roomId);
      log.info("booking {} released room={}", bookingId, roomId);
    } catch (HotelClientException ex) {
      if (ex.getCode() != ErrorCode.ROOM_NOT_FOUND) {
        return failed(bookingId, roomId, ex);
      }
      log.info("booking {} room={} no longer exists, nothing to release", bookingId, roomId);
    } catch (RuntimeException ex) {
      // Любой сбой release — не ошибка запроса клиента: бронь уже отменена, добирает reaper.
      return failed(bookingId, roomId, ex);
    }
    bookingSteps.markHotelReleased(bookingId);
    return true;
  }

  private static boolean failed(long bookingId, Long roomId, RuntimeException ex) {
    log.warn(
        "booking {} release of room={} failed, reaper will retry: {}",
        bookingId,
        roomId,
        ex.toString());
    return false;
  }
}
