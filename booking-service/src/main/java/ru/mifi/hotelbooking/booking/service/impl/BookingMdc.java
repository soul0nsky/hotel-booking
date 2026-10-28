package ru.mifi.hotelbooking.booking.service.impl;

import org.slf4j.MDC;
import ru.mifi.hotelbooking.booking.entity.Booking;

/**
 * {@code bookingId} и {@code requestId} в MDC на время работы с бронью (ADR-008): ими помечены и
 * строки, которые пишет не сага, — ретраи Resilience4J, ответы Hotel. Снимать — в {@code finally}.
 */
final class BookingMdc {

  static final String BOOKING_ID = "bookingId";
  static final String REQUEST_ID = "requestId";

  private BookingMdc() {}

  static void put(Booking booking) {
    MDC.put(BOOKING_ID, String.valueOf(booking.getId()));
    MDC.put(REQUEST_ID, String.valueOf(booking.getRequestId()));
  }

  static void clear() {
    MDC.remove(BOOKING_ID);
    MDC.remove(REQUEST_ID);
  }
}
