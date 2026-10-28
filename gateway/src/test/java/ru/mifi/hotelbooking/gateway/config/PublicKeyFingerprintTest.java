package ru.mifi.hotelbooking.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class PublicKeyFingerprintTest {

  // SHA-256 общего keys/public.pem; одна и та же константа во всех трёх модулях (ADR-002).
  private static final String EXPECTED_SHA256 =
      "15e54bd3396b4e6d8333926c3eeaae5af22f6dbc0d8e91c76ab9f52345c8300a";

  @Test
  @DisplayName("Копия keys/public.pem совпадает с эталонной по SHA-256")
  void publicKey_classpathCopy_matchesExpectedFingerprint()
      throws IOException, NoSuchAlgorithmException {
    // given
    ClassPathResource resource = new ClassPathResource("keys/public.pem");

    // when
    String actual;
    try (InputStream in = resource.getInputStream()) {
      actual =
          HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(in.readAllBytes()));
    }

    // then
    assertThat(actual).isEqualTo(EXPECTED_SHA256);
  }
}
