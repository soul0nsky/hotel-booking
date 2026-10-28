package ru.mifi.hotelbooking.booking.client.dto;

import java.time.LocalDate;

/** Тело {@code POST /api/rooms/{id}/confirm-availability} (api-hotel.md §INTERNAL). */
public record ConfirmAvailabilityRequest(
    Long bookingId, String requestId, LocalDate startDate, LocalDate endDate) {}
