package ru.mifi.hotelbooking.hotel.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import ru.mifi.hotelbooking.hotel.validation.DateRange;
import ru.mifi.hotelbooking.hotel.validation.EndDateAfterStartDate;

/** {@code requestId} — ключ попытки {@code "<bookingId>:<roomId>"}, его строит Booking. */
@EndDateAfterStartDate
public record ConfirmAvailabilityRequest(
    @NotNull Long bookingId,
    @NotBlank @Size(max = 100) String requestId,
    @NotNull LocalDate startDate,
    @NotNull LocalDate endDate)
    implements DateRange {}
