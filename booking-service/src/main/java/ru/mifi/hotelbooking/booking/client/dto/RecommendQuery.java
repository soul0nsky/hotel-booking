package ru.mifi.hotelbooking.booking.client.dto;

import java.time.LocalDate;

/** Параметры {@code GET /api/rooms/recommend}; {@code null} — параметр не передаётся. */
public record RecommendQuery(
    LocalDate startDate, LocalDate endDate, Long hotelId, Integer minCapacity, Integer limit) {}
