package ru.mifi.hotelbooking.booking.client.dto;

/** Тело {@code POST /api/rooms/{id}/release} (api-hotel.md §INTERNAL). */
public record ReleaseRequest(Long bookingId, String requestId) {}
