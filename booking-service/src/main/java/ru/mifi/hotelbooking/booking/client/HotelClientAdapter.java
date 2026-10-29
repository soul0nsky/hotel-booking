package ru.mifi.hotelbooking.booking.client;

import java.time.LocalDate;
import java.util.List;
import ru.mifi.hotelbooking.booking.client.dto.RecommendQuery;
import ru.mifi.hotelbooking.booking.client.dto.ReservationResponse;
import ru.mifi.hotelbooking.booking.client.dto.RoomResponse;

/**
 * Вызовы Hotel с Retry/CircuitBreaker и переводом ответов в доменные исключения (ADR-005,
 * docs/saga.md §«Исходы POST /api/bookings»):
 *
 * <ul>
 *   <li>409 → {@link ru.mifi.hotelbooking.booking.exception.RoomConflictException} с кодом Hotel;
 *   <li>прочие 4xx → {@link ru.mifi.hotelbooking.booking.exception.HotelClientException};
 *   <li>5xx, тайм-аут, нет соединения или инстанса → {@link
 *       ru.mifi.hotelbooking.booking.exception.HotelUnavailableException} после ретраев;
 *   <li>breaker OPEN → {@code CallNotPermittedException} без вызова Hotel.
 * </ul>
 */
public interface HotelClientAdapter {

  /** Ключ попытки для Hotel: строится из id брони Booking, клиент на него не влияет. */
  static String attemptKey(long bookingId, long roomId) {
    return bookingId + ":" + roomId;
  }

  /** Блокирует номер под бронь; instance {@code hotel} (Retry + CircuitBreaker). */
  ReservationResponse confirm(long bookingId, long roomId, LocalDate startDate, LocalDate endDate);

  /**
   * Снимает блокировку (компенсация); instance {@code hotelRelease} — только Retry: компенсация
   * должна проходить и при открытом breaker.
   */
  ReservationResponse release(long bookingId, long roomId);

  /** Рекомендованные номера в порядке Hotel; instance {@code hotel}. */
  List<RoomResponse> recommend(RecommendQuery query);
}
