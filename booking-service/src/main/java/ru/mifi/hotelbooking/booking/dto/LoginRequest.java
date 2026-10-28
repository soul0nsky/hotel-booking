package ru.mifi.hotelbooking.booking.dto;

import jakarta.validation.constraints.NotBlank;

/** Без ограничений формата: неверный логин должен дать 401, а не подсказку 400. */
public record LoginRequest(@NotBlank String username, @NotBlank String password) {}
