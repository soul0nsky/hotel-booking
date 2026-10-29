package ru.mifi.hotelbooking.hotel.dto;

import static ru.mifi.hotelbooking.hotel.dto.ConfirmAvailabilityRequest.ATTEMPT_KEY;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record ReleaseRequest(
    @NotNull Long bookingId, @NotNull @Pattern(regexp = ATTEMPT_KEY) String requestId) {}
