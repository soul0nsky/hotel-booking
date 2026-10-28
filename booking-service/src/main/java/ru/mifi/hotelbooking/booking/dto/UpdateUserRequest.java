package ru.mifi.hotelbooking.booking.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.validation.MaxUtf8Bytes;

/** PATCH: {@code null} — поле не менять. */
public record UpdateUserRequest(
    @Size(min = 3, max = 50) @Pattern(regexp = "[A-Za-z0-9_.-]+") String username,
    // @NotBlank запретил бы null; строка из одних пробелов — 400 (общее соглашение о PATCH).
    @Size(min = 8, max = 72)
        @MaxUtf8Bytes(72)
        @Pattern(regexp = "(?s).*\\S.*", message = "must not be blank")
        String password,
    Role role) {}
