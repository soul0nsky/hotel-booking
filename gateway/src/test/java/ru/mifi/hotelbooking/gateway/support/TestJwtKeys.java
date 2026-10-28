package ru.mifi.hotelbooking.gateway.support;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Тестовая RSA-пара, создаваемая при запуске тестов: приватный ключ Booking не попадает в другие
 * модули (ADR-002), а токены для проверки Gateway подписываются этой парой.
 */
public final class TestJwtKeys {

  public static final String ISSUER = "booking-service";

  private static final KeyPair KEY_PAIR = generateKeyPair();
  private static final Path PUBLIC_KEY_FILE = writePublicKeyPem();
  private static final JwtEncoder ENCODER = createEncoder();

  private TestJwtKeys() {}

  /** Значение для {@code spring.security.oauth2.resourceserver.jwt.public-key-location}. */
  public static String publicKeyLocation() {
    return PUBLIC_KEY_FILE.toUri().toString();
  }

  public static String token(String issuer, String... roles) {
    Instant now = Instant.now();
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer(issuer)
            .subject("test-user")
            .claim("uid", 1L)
            .claim("roles", List.of(roles))
            .issuedAt(now)
            .expiresAt(now.plusSeconds(3600))
            .build();
    JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
    return ENCODER.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
  }

  /**
   * Меняет символ в середине подписи. Последний символ base64url несёт неиспользуемые биты, его
   * замена может не изменить подпись — поэтому не конец.
   */
  public static String withTamperedSignature(String token) {
    int index = token.lastIndexOf('.') + 10;
    char replacement = token.charAt(index) == 'A' ? 'B' : 'A';
    return token.substring(0, index) + replacement + token.substring(index + 1);
  }

  private static KeyPair generateKeyPair() {
    try {
      KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
      generator.initialize(2048);
      return generator.generateKeyPair();
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("RSA недоступен в JVM", e);
    }
  }

  private static Path writePublicKeyPem() {
    String body =
        Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
            .encodeToString(KEY_PAIR.getPublic().getEncoded());
    String pem = "-----BEGIN PUBLIC KEY-----\n" + body + "\n-----END PUBLIC KEY-----\n";
    try {
      Path file = Files.createTempFile("test-public", ".pem");
      file.toFile().deleteOnExit();
      return Files.writeString(file, pem, StandardCharsets.US_ASCII);
    } catch (IOException e) {
      throw new IllegalStateException("Не удалось записать тестовый публичный ключ", e);
    }
  }

  private static JwtEncoder createEncoder() {
    RSAKey jwk =
        new RSAKey.Builder((RSAPublicKey) KEY_PAIR.getPublic())
            .privateKey((RSAPrivateKey) KEY_PAIR.getPrivate())
            .build();
    return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
  }
}
