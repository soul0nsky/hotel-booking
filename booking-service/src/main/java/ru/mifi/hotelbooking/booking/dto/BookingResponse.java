package ru.mifi.hotelbooking.booking.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;

public record BookingResponse(
    Long id,
    Long userId,
    Long roomId,
    LocalDate startDate,
    LocalDate endDate,
    BookingStatus status,
    UUID requestId,
    Instant createdAt,
    Instant updatedAt) {}
