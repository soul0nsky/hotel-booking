package ru.mifi.hotelbooking.booking.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.autoconfigure.security.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.resource.OAuth2ResourceServerConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.web.SecurityFilterChain;
import ru.mifi.hotelbooking.booking.repository.UserRepository;
import ru.mifi.hotelbooking.booking.security.ExistingUserJwtAuthenticationConverter;
import ru.mifi.hotelbooking.booking.security.SecurityErrorHandler;

/**
 * Booking выпускает токены и сам же их проверяет (ADR-002): Gateway — не единственная линия защиты.
 * Без токена открыты регистрация, вход и служебные пути (README §«Служебные пути»): агрегатор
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
      HttpSecurity http, SecurityErrorHandler errorHandler, UserRepository userRepository)
      throws Exception {
    return http.csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(this::authorizeRequests)
        .exceptionHandling(
            e -> e.authenticationEntryPoint(errorHandler).accessDeniedHandler(errorHandler))
        .oauth2ResourceServer(rs -> resourceServer(rs, errorHandler, userRepository))
        .build();
  }

  /**
   * Зона роли — здесь, точное правило — {@code @PreAuthorize}: путь без аннотации не откроется
   * чужой роли.
   */
  private void authorizeRequests(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          auth) {
    publicPaths(auth);
    // состояние breaker'ов и ретраев — служебная информация, не для USER
    auth.requestMatchers(EndpointRequest.to("circuitbreakers", "retries"))
        .hasRole("ADMIN")
        .requestMatchers("/api/**")
        .hasAnyRole("USER", "ADMIN")
        .anyRequest()
        .denyAll();
  }

  private void publicPaths(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          auth) {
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
        .permitAll();
  }

  private void resourceServer(
      OAuth2ResourceServerConfigurer<HttpSecurity> resourceServer,
      SecurityErrorHandler errorHandler,
      UserRepository userRepository) {
    resourceServer
        .jwt(
            jwt ->
                jwt.jwtAuthenticationConverter(
                    new ExistingUserJwtAuthenticationConverter(userRepository)))
        .authenticationEntryPoint(errorHandler)
        .accessDeniedHandler(errorHandler);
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
}
