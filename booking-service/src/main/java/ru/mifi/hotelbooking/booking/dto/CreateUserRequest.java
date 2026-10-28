package ru.mifi.hotelbooking.booking.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.validation.MaxUtf8Bytes;

public record CreateUserRequest(
    @NotBlank @Size(min = 3, max = 50) @Pattern(regexp = "[A-Za-z0-9_.-]+") String username,
    @NotBlank @Size(min = 8, max = 72) @MaxUtf8Bytes(72) String password,
    @NotNull Role role) {}
