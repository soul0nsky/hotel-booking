package ru.mifi.hotelbooking.booking.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import ru.mifi.hotelbooking.booking.config.JwtConfig;
import ru.mifi.hotelbooking.booking.config.JwtProperties;

class JwtServiceTest {

  private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);

  @Test
  @DisplayName("Токен подписан dev-ключом, проверяется keys/public.pem и несёт claims ADR-002")
  void issue_spikeUser_containsAdrClaims() throws Exception {
    // given
    JwtProperties properties =
        new JwtProperties(
            "booking-service", new ClassPathResource("keys/dev-private.pem"), Duration.ofHours(1));
    JwtService jwtService =
        new JwtService(
            new JwtConfig().jwtEncoder(properties), properties, Clock.fixed(NOW, ZoneOffset.UTC));

    // when
    String token = jwtService.issue("spike-user", 1L, List.of("USER"));

    // then
    Jwt jwt = NimbusJwtDecoder.withPublicKey(readPublicKey()).build().decode(token);
    assertThat(jwt.getHeaders()).containsEntry("alg", "RS256");
    assertThat(jwt.getClaimAsString("iss")).isEqualTo("booking-service");
    assertThat(jwt.getSubject()).isEqualTo("spike-user");
    assertThat(jwt.<Long>getClaim("uid")).isEqualTo(1L);
    assertThat(jwt.getClaimAsStringList("roles")).containsExactly("USER");
    assertThat(jwt.getIssuedAt()).isEqualTo(NOW);
    assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).hasSeconds(3600);
  }

  private static RSAPublicKey readPublicKey() throws Exception {
    try (InputStream in = new ClassPathResource("keys/public.pem").getInputStream()) {
      return RsaKeyConverters.x509().convert(in);
    }
  }
}
