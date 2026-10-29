package ru.mifi.hotelbooking.booking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import ru.mifi.hotelbooking.booking.client.HotelClientAdapter;
import ru.mifi.hotelbooking.booking.exception.ErrorCode;
import ru.mifi.hotelbooking.booking.exception.HotelClientException;
import ru.mifi.hotelbooking.booking.exception.RoomConflictException;

/**
 * Снятие блокировки в Hotel — одно место для саги, отмены пользователем и reaper (docs/saga.md
 * §«Отмена»). Release идемпотентен в Hotel, повторный вызов безопасен.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReservationReleaser {

  private final HotelClientAdapter hotelClientAdapter;
  private final BookingSteps bookingSteps;

  /**
   * Вызов {@link HotelClientAdapter#release}. Неуспех не бросается: {@code hotel_released} остаётся
   * {@code false}, добирает reaper.
   *
   * @return {@code true}, если {@code hotel_released} выставлен
   */
  public boolean release(long bookingId, Long roomId) {
    if (roomId == null) {
      log.info("booking {} has no room, nothing to release", bookingId);
    } else if (!releaseInHotel(bookingId, roomId)) {
      return false;
    }
    bookingSteps.markHotelReleased(bookingId);
    return true;
  }

  /** {@code true}, если Hotel подтвердил, что ACTIVE-резервации брони под этим ключом нет. */
  private boolean releaseInHotel(long bookingId, long roomId) {
    try {
      hotelClientAdapter.release(bookingId, roomId);
      log.info("booking {} released room={}", bookingId, roomId);
      return true;
    } catch (HotelClientException ex) {
      if (ex.getCode() != ErrorCode.ROOM_NOT_FOUND) {
        return failed(bookingId, roomId, ex);
      }
      log.info("booking {} room={} no longer exists, nothing to release", bookingId, roomId);
      return true;
    } catch (RoomConflictException ex) {
      // ключ строится из id этой брони: 409 значит, под ним чужая резервация, а нашей нет
      log.error(
          "booking {} release of room={} rejected, key belongs to another booking: {}",
          bookingId,
          roomId,
          ex.getMessage());
      return true;
    } catch (RuntimeException ex) {
      // Любой сбой release — не ошибка запроса клиента: бронь уже отменена, добирает reaper.
      return failed(bookingId, roomId, ex);
    }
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
