package ru.mifi.hotelbooking.booking.security;

/**
 * Текущий пользователь из JWT. Параметр этого типа в методе контроллера заполняет {@link
 * AuthenticatedUserArgumentResolver} — единственное место, где читается claim {@code uid}.
 */
public record AuthenticatedUser(Long id, boolean admin) {}
