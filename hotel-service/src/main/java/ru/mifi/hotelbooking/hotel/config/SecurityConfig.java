package ru.mifi.hotelbooking.hotel.config;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.resource.OAuth2ResourceServerConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import ru.mifi.hotelbooking.hotel.security.SecurityErrorHandler;

/**
 * Hotel проверяет JWT сам, даже за Gateway (ADR-002, защита в глубину): прямой вызов на порт
 * сервиса без токена получает 401.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

  // README §«Служебные пути»: без api-docs агрегатор Swagger на Gateway не заберёт спецификацию
  private static final String[] PUBLIC_PATHS = {
    "/actuator/health/**", "/actuator/info", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html"
  };

  // шаги саги Booking (ADR-003)
  private static final String[] INTERNAL_PATHS = {
    "/api/rooms/*/confirm-availability", "/api/rooms/*/release"
  };

  @Bean
  public SecurityFilterChain securityFilterChain(
      HttpSecurity http, SecurityErrorHandler securityErrorHandler) throws Exception {
    return http.csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(this::authorizeRequests)
        .oauth2ResourceServer(rs -> resourceServer(rs, securityErrorHandler))
        .exceptionHandling(
            ex ->
                ex.authenticationEntryPoint(securityErrorHandler)
                    .accessDeniedHandler(securityErrorHandler))
        .build();
  }

  /**
   * Зона роли — здесь, точное правило — {@code @PreAuthorize}: путь без аннотации не откроется
   * чужой роли.
   */
  private void authorizeRequests(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          auth) {
    auth
        // Иначе ответ 400/403 при error-dispatch на /error превращается в 401.
        .dispatcherTypeMatchers(DispatcherType.ERROR)
        .permitAll()
        .requestMatchers(PUBLIC_PATHS)
        .permitAll()
        .requestMatchers(HttpMethod.POST, INTERNAL_PATHS)
        .hasRole("SERVICE")
        .requestMatchers(HttpMethod.GET, "/api/rooms/recommend")
        .hasAnyRole("USER", "ADMIN", "SERVICE")
        .requestMatchers("/api/**")
        .hasAnyRole("USER", "ADMIN")
        .anyRequest()
        .denyAll();
  }

  private void resourceServer(
      OAuth2ResourceServerConfigurer<HttpSecurity> resourceServer,
      SecurityErrorHandler securityErrorHandler) {
    resourceServer
        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
        .authenticationEntryPoint(securityErrorHandler)
        .accessDeniedHandler(securityErrorHandler);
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
