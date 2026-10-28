package ru.mifi.hotelbooking.booking.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import ru.mifi.hotelbooking.booking.config.JwtProperties;

/** Выпускает access-токен RS256 с claims по ADR-002. */
@Service
public class JwtService {

  private final JwtEncoder jwtEncoder;
  private final JwtProperties properties;
  private final Clock clock;

  public JwtService(JwtEncoder jwtEncoder, JwtProperties properties, Clock clock) {
    this.jwtEncoder = jwtEncoder;
    this.properties = properties;
    this.clock = clock;
  }

  public String issue(String username, long userId, List<String> roles) {
    // В JWT время в секундах; без усечения exp - iat в токене мог бы отличаться от ttl.
    Instant issuedAt = clock.instant().truncatedTo(ChronoUnit.SECONDS);
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer(properties.issuer())
            .subject(username)
            .claim("uid", userId)
            .claim("roles", roles)
            .issuedAt(issuedAt)
            .expiresAt(issuedAt.plus(properties.ttl()))
            .build();
    JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
    return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
  }

  public long ttlSeconds() {
    return properties.ttl().toSeconds();
  }
}
