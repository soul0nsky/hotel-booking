package ru.mifi.hotelbooking.booking.service;

import ru.mifi.hotelbooking.booking.dto.BookingResponse;
import ru.mifi.hotelbooking.booking.dto.CreateBookingRequest;
import ru.mifi.hotelbooking.booking.security.AuthenticatedUser;

/** Создание (сага) и отмена броней; чтение — {@link BookingQueryService}. */
public interface BookingService {

  /**
   * Идемпотентно по {@code (userId, requestId)}: повтор возвращает существующую бронь.
   *
   * @throws ru.mifi.hotelbooking.booking.exception.BookingCancelledException сага отменила бронь
   */
  BookingCreation create(Long userId, CreateBookingRequest request);

  /** Своя бронь; ADMIN — любая. CANCELLED возвращается без изменений. */
  BookingResponse cancel(Long id, AuthenticatedUser currentUser);
}
