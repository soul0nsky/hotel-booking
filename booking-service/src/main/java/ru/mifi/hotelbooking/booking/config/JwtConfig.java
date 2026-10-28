package ru.mifi.hotelbooking.booking.config;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class JwtConfig {

  @Bean
  public JwtEncoder jwtEncoder(JwtProperties properties)
      throws IOException, GeneralSecurityException {
    RSAPrivateKey privateKey = readPrivateKey(properties);
    RSAKey jwk = new RSAKey.Builder(derivePublicKey(privateKey)).privateKey(privateKey).build();
    return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
  }

  @Bean
  public Clock clock() {
    return Clock.systemUTC();
  }

  private static RSAPrivateKey readPrivateKey(JwtProperties properties) throws IOException {
    try (InputStream in = properties.privateKeyLocation().getInputStream()) {
      return RsaKeyConverters.pkcs8().convert(in);
    }
  }

  /**
   * Публичная часть JWK берётся из самого приватного ключа, а не из keys/public.pem: так пара для
   * подписи не может разойтись, а совпадение с public.pem проверяет тест на вход.
   */
  private static RSAPublicKey derivePublicKey(RSAPrivateKey privateKey)
      throws GeneralSecurityException {
    RSAPrivateCrtKey crt = (RSAPrivateCrtKey) privateKey;
    RSAPublicKeySpec spec = new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent());
    return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(spec);
  }
}
