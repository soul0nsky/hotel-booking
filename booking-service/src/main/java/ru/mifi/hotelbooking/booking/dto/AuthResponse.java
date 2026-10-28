package ru.mifi.hotelbooking.booking.dto;

/** Ответ входа и регистрации (security.md): {@code tokenType} всегда "Bearer". */
public record AuthResponse(String accessToken, String tokenType, long expiresIn) {

  public static final String BEARER = "Bearer";

  public static AuthResponse bearer(String accessToken, long expiresIn) {
    return new AuthResponse(accessToken, BEARER, expiresIn);
  }
}
