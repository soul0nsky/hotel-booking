package ru.mifi.hotelbooking.booking.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

/** JWT для MockMvc с claims по ADR-002/ADR-003, без реальных ключей. */
public final class TestJwt {

  private TestJwt() {}

  public static JwtRequestPostProcessor user(long uid) {
    return token(uid, "ROLE_USER");
  }

  public static JwtRequestPostProcessor admin(long uid) {
    return token(uid, "ROLE_ADMIN");
  }

  private static JwtRequestPostProcessor token(long uid, String authority) {
    return jwt()
        .jwt(j -> j.subject("user" + uid).claim("uid", uid))
        .authorities(new SimpleGrantedAuthority(authority));
  }
}
