package ru.mifi.hotelbooking.hotel.support;

import java.time.Instant;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import ru.mifi.hotelbooking.hotel.security.SecurityErrorHandler;

/**
 * Безопасность web-слоя в тестах: роли проверяет {@code @PreAuthorize}, пользователя подставляет
 * {@code jwt().authorities(...)}. Боевая цепочка (ключи, 401) проверяется в {@code
 * SecurityConfigTest}; здесь только то, что нужно для ролей: без CSRF и сессий, как у API без
 * cookie.
 */
@TestConfiguration
@EnableMethodSecurity
@Import({FixedClockTestConfig.class, SecurityErrorHandler.class})
public class WebMvcSecurityTestConfig {

  public static final Instant NOW = FixedClockTestConfig.NOW;

  @Bean
  SecurityFilterChain testSecurityFilterChain(
      HttpSecurity http, SecurityErrorHandler securityErrorHandler) throws Exception {
    return http.csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
        .exceptionHandling(
            ex ->
                ex.authenticationEntryPoint(securityErrorHandler)
                    .accessDeniedHandler(securityErrorHandler))
        .build();
  }
}
