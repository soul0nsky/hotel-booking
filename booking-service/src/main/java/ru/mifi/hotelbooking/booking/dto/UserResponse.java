package ru.mifi.hotelbooking.booking.dto;

import java.time.Instant;
import ru.mifi.hotelbooking.booking.entity.Role;

public record UserResponse(Long id, String username, Role role, Instant createdAt) {}
