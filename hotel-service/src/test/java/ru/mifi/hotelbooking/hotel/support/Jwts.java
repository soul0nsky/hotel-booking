package ru.mifi.hotelbooking.hotel.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Пользователи с ролями из claim {@code roles} (security.md: роль X -> ROLE_X). */
public final class Jwts {

  private Jwts() {}

  public static RequestPostProcessor admin() {
    return withRole("ADMIN");
  }

  public static RequestPostProcessor user() {
    return withRole("USER");
  }

  public static RequestPostProcessor service() {
    return withRole("SERVICE");
  }

  private static RequestPostProcessor withRole(String role) {
    return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }
}
