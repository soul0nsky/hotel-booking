package ru.mifi.hotelbooking.booking.service;

import ru.mifi.hotelbooking.booking.dto.BookingResponse;

/**
 * Итог {@code POST /api/bookings}: {@code created = false} — повтор {@code requestId}, сага не
 * запускалась, бронь в текущем статусе (200 вместо 201).
 */
public record BookingCreation(BookingResponse booking, boolean created) {}
