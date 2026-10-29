package ru.mifi.hotelbooking.booking.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.UUID;
import ru.mifi.hotelbooking.booking.validation.ValidBookingRequest;

/**
 * Тело {@code POST /api/bookings} (docs/saga.md §«Исходы POST /api/bookings»). Даты и
 * обязательность {@code roomId} проверяет {@link ValidBookingRequest}: «сегодня» берётся из бина
 * {@code Clock}, которого не видит {@code @FutureOrPresent}.
 */
@ValidBookingRequest
public record CreateBookingRequest(
    @Schema(
            description =
                "Ключ идемпотентности клиента: повтор с тем же ключом — 200 с той же бронью")
        @NotNull
        UUID requestId,
    @Schema(description = "Номер; обязателен при autoSelect = false, при true игнорируется")
        Long roomId,
    @Schema(description = "Автоподбор номера по рекомендациям Hotel", defaultValue = "false")
        boolean autoSelect,
    @Schema(description = "Необязательный фильтр автоподбора") Long hotelId,
    @Schema(description = "Дата заезда, не раньше сегодня") @NotNull LocalDate startDate,
    @Schema(description = "Дата выезда, позже даты заезда") @NotNull LocalDate endDate) {}
