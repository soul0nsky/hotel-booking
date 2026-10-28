package ru.mifi.hotelbooking.booking.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import ru.mifi.hotelbooking.booking.security.SecurityErrorHandler;

/**
 * Booking выпускает токены и сам же их проверяет (ADR-002): Gateway — не единственная линия защиты.
 * Без токена открыты регистрация, вход и служебные пути из security.md «Открытые пути»: агрегатор
 * Swagger на Gateway забирает спецификацию без токена.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

  @Bean
  public SecurityErrorHandler securityErrorHandler(ObjectMapper objectMapper, Clock clock) {
    return new SecurityErrorHandler(objectMapper, clock);
  }

  @Bean
  public SecurityFilterChain securityFilterChain(
      HttpSecurity http, SecurityErrorHandler errorHandler) throws Exception {
    return http.csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            auth ->
                auth
                    // Иначе ответ 400/403 при error-dispatch на /error превращается в 401.
                    .dispatcherTypeMatchers(DispatcherType.ERROR)
                    .permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login")
                    .permitAll()
                    .requestMatchers(
                        "/actuator/health/**",
                        "/actuator/info",
                        "/v3/api-docs/**",
                        "/swagger-ui/**",
                        "/swagger-ui.html")
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        .exceptionHandling(
            e -> e.authenticationEntryPoint(errorHandler).accessDeniedHandler(errorHandler))
        .oauth2ResourceServer(
            rs ->
                rs.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                    .authenticationEntryPoint(errorHandler)
                    .accessDeniedHandler(errorHandler))
        .build();
  }

  /**
   * Boot при {@code public-key-location} игнорирует {@code issuer-uri} (валидаторы — только {@code
   * JwtValidators.createDefault()}), но добавляет к декодеру все бины {@code
   * OAuth2TokenValidator<Jwt>}. Так issuer проверяется без собственного {@code JwtDecoder}.
   * Свойство {@code issuer-uri} рядом с {@code public-key-location} ломает старт декодера: Boot
   * выбирает OIDC discovery по адресу "booking-service".
   */
  @Bean
  public OAuth2TokenValidator<Jwt> issuerValidator(
      @Value("${hotelbooking.security.jwt.issuer}") String issuer) {
    return new JwtIssuerValidator(issuer);
  }

  private static Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter() {
    JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
    authorities.setAuthoritiesClaimName("roles");
    authorities.setAuthorityPrefix("ROLE_");
    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(authorities);
    return converter;
  }
}
