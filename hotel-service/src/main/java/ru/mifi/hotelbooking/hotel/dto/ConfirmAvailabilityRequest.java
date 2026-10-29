package ru.mifi.hotelbooking.hotel.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import ru.mifi.hotelbooking.hotel.validation.DateRange;
import ru.mifi.hotelbooking.hotel.validation.EndDateAfterStartDate;

/** {@code requestId} — ключ попытки {@code "<bookingId>:<roomId>"}, его строит Booking. */
@EndDateAfterStartDate
public record ConfirmAvailabilityRequest(
    @NotNull Long bookingId,
    @NotNull @Pattern(regexp = ATTEMPT_KEY) String requestId,
    @NotNull LocalDate startDate,
    @NotNull LocalDate endDate)
    implements DateRange {

  public static final String ATTEMPT_KEY = "\\d{1,19}:\\d{1,19}";
}
