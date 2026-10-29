package ru.mifi.hotelbooking.booking.service.impl;

import java.util.Optional;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.repository.BookingRepository;
import ru.mifi.hotelbooking.booking.security.AuthenticatedUser;

/** Правило видимости брони: ADMIN видит любую, остальные — только свои. */
final class BookingVisibility {

  private BookingVisibility() {}

  static Optional<Booking> find(
      BookingRepository bookingRepository, Long id, AuthenticatedUser currentUser) {
    return currentUser.admin()
        ? bookingRepository.findById(id)
        : bookingRepository.findByIdAndUserId(id, currentUser.id());
  }
}
