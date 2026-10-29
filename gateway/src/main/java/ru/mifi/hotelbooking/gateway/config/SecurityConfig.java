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
import ru.mifi.hotelbooking.gateway.exception.ErrorDtoAccessDeniedHandler;
import ru.mifi.hotelbooking.gateway.exception.ErrorDtoAuthenticationEntryPoint;

/**
 * Ранний 401 на входе (ADR-002). Security — это WebFilter, он выполняется до маршрутизации и
 * GlobalFilter'ов, поэтому INTERNAL-путь без токена получает 401, а с токеном — 404 от
 * InternalPathBlockFilter. Роли здесь не проверяются: авторизация по ролям — дело сервисов.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

  /** Пути без токена (README, §Служебные пути): health, документация и агрегатор спецификаций. */
  private static final String[] PUBLIC_PATHS = {
    "/actuator/health/**",
    "/actuator/info",
    "/v3/api-docs/**",
    "/swagger-ui/**",
    "/swagger-ui.html",
    "/hotel-service/v3/api-docs",
    "/booking-service/v3/api-docs"
  };

  @Bean
  public SecurityWebFilterChain securityWebFilterChain(
      ServerHttpSecurity http,
      ErrorDtoAuthenticationEntryPoint authenticationEntryPoint,
      ErrorDtoAccessDeniedHandler accessDeniedHandler) {
    return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
        .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
        .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
        .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
        .authorizeExchange(this::authorizeExchanges)
        .exceptionHandling(
            exceptions ->
                exceptions
                    .authenticationEntryPoint(authenticationEntryPoint)
                    .accessDeniedHandler(accessDeniedHandler))
        .oauth2ResourceServer(
            rs -> resourceServer(rs, authenticationEntryPoint, accessDeniedHandler))
        .build();
  }

  private void authorizeExchanges(ServerHttpSecurity.AuthorizeExchangeSpec exchange) {
    exchange
        .pathMatchers(HttpMethod.POST, "/api/auth/**")
        .permitAll()
        .pathMatchers(PUBLIC_PATHS)
        .permitAll()
        .anyExchange()
        .authenticated();
  }

  // У Resource Server свой entry point для битого токена — без этого 401 придёт без тела.
  private void resourceServer(
      ServerHttpSecurity.OAuth2ResourceServerSpec resourceServer,
      ErrorDtoAuthenticationEntryPoint authenticationEntryPoint,
      ErrorDtoAccessDeniedHandler accessDeniedHandler) {
    resourceServer
        .jwt(jwt -> {})
        .authenticationEntryPoint(authenticationEntryPoint)
        .accessDeniedHandler(accessDeniedHandler);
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
