package ru.mifi.hotelbooking.booking.client.dto;

import java.time.LocalDate;

/** Ответ Hotel на confirm/release; даты {@code null} у «надгробия» RELEASED. */
public record ReservationResponse(
    Long reservationId,
    Long roomId,
    Long bookingId,
    String requestId,
    LocalDate startDate,
    LocalDate endDate,
    String status) {}
