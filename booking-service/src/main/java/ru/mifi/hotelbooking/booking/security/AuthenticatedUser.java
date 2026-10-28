package ru.mifi.hotelbooking.booking.security;

/**
 * Текущий пользователь из JWT. Параметр этого типа в методе контроллера заполняет {@link
 * AuthenticatedUserArgumentResolver} — единственное место, где claim {@code uid} становится текущим
 * пользователем (существование проверяет {@link ExistingUserJwtAuthenticationConverter}).
 */
public record AuthenticatedUser(Long id, boolean admin) {}
