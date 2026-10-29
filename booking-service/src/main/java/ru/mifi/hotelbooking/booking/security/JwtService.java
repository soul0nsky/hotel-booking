package ru.mifi.hotelbooking.booking.security;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.stereotype.Service;
import ru.mifi.hotelbooking.booking.config.JwtProperties;

/** Выпускает access-токен RS256 с claims по ADR-002. */
@Service
@RequiredArgsConstructor
public class JwtService {

  private final JwtEncoder jwtEncoder;
  private final JwtProperties properties;
  private final Clock clock;

  public String issue(String username, long userId, List<String> roles) {
    return JwtTokens.encode(
            jwtEncoder,
            properties.issuer(),
            clock.instant(),
            properties.ttl(),
            username,
            Map.of("uid", userId, "roles", roles))
        .getTokenValue();
  }

  public long ttlSeconds() {
    return properties.ttl().toSeconds();
  }
}
