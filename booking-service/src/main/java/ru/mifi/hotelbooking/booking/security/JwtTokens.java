package ru.mifi.hotelbooking.booking.security;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

/** Общий выпуск JWT RS256 для пользовательского и сервисного токенов (ADR-002). */
public final class JwtTokens {

  private JwtTokens() {}

  public static Jwt encode(
      JwtEncoder encoder,
      String issuer,
      Instant now,
      Duration ttl,
      String subject,
      Map<String, Object> claims) {
    // В JWT время в секундах; без усечения exp - iat в токене мог бы отличаться от ttl.
    Instant issuedAt = now.truncatedTo(ChronoUnit.SECONDS);
    JwtClaimsSet claimsSet =
        JwtClaimsSet.builder()
            .issuer(issuer)
            .subject(subject)
            .claims(target -> target.putAll(claims))
            .issuedAt(issuedAt)
            .expiresAt(issuedAt.plus(ttl))
            .build();
    JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
    return encoder.encode(JwtEncoderParameters.from(header, claimsSet));
  }
}
