package ru.mifi.hotelbooking.booking.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.stereotype.Component;
import ru.mifi.hotelbooking.booking.config.JwtProperties;

/**
 * Сервисный JWT Booking → Hotel (ADR-003): {@code sub = booking-service}, {@code roles =
 * [SERVICE]}, без {@code uid}, живёт 5 минут. Кэшируется и перевыпускается за 30 с до истечения,
 * чтобы токен не истёк, пока запрос идёт к Hotel (с ретраями — до ~7 с).
 */
@Component
@RequiredArgsConstructor
public class ServiceTokenProvider {

  static final String SUBJECT = "booking-service";
  static final List<String> ROLES = List.of("SERVICE");
  static final Duration TTL = Duration.ofMinutes(5);
  static final Duration REFRESH_BEFORE_EXPIRY = Duration.ofSeconds(30);

  private final JwtEncoder jwtEncoder;
  private final JwtProperties properties;
  private final Clock clock;

  private Jwt cached;

  public synchronized String token() {
    Instant now = clock.instant();
    if (cached == null || !now.isBefore(cached.getExpiresAt().minus(REFRESH_BEFORE_EXPIRY))) {
      cached = issue(now);
    }
    return cached.getTokenValue();
  }

  private Jwt issue(Instant now) {
    return JwtTokens.encode(
        jwtEncoder, properties.issuer(), now, TTL, SUBJECT, Map.of("roles", ROLES));
  }
}
