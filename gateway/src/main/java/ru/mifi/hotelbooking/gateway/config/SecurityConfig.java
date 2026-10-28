package ru.mifi.hotelbooking.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;

/**
 * Ранний 401 на входе (ADR-002). Security — это WebFilter, он выполняется до маршрутизации и
 * GlobalFilter'ов, поэтому INTERNAL-путь без токена получает 401, а с токеном — 404 от
 * InternalPathBlockFilter. Роли здесь не проверяются: авторизация по ролям — дело сервисов.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

  @Bean
  public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
    return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
        .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
        .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
        .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
        .authorizeExchange(
            exchange ->
                exchange
                    .pathMatchers(HttpMethod.POST, "/api/auth/**")
                    .permitAll()
                    .pathMatchers("/actuator/health/**")
                    .permitAll()
                    .anyExchange()
                    .authenticated())
        .oauth2ResourceServer(rs -> rs.jwt(jwt -> {}))
        .build();
  }

  /**
   * Boot при {@code public-key-location} игнорирует {@code issuer-uri}, но добавляет к декодеру все
   * бины {@code OAuth2TokenValidator<Jwt>}; так issuer проверяется без своего декодера.
   */
  @Bean
  public OAuth2TokenValidator<Jwt> issuerValidator(
      @Value("${hotelbooking.security.jwt.issuer}") String issuer) {
    return new JwtIssuerValidator(issuer);
  }
}
