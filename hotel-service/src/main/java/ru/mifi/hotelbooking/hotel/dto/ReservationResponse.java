package ru.mifi.hotelbooking.hotel.dto;

import java.time.LocalDate;

/**
 * Даты {@code null} у «надгробия» — release, пришедшего раньше confirm; status — ACTIVE | RELEASED.
 */
public record ReservationResponse(
    Long reservationId,
    Long roomId,
    Long bookingId,
    String requestId,
    LocalDate startDate,
    LocalDate endDate,
    String status) {}
