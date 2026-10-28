package ru.mifi.hotelbooking.hotel.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReleaseRequest(
    @NotNull Long bookingId, @NotBlank @Size(max = 100) String requestId) {}
