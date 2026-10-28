package ru.mifi.hotelbooking.hotel.support;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Безопасность web-слоя в тестах: роли проверяет {@code @PreAuthorize}, пользователя подставляет
 * {@code jwt().authorities(...)}. Боевую цепочку (ключи, 401) делает T-004 — здесь только то, что
 * нужно для проверки ролей: без CSRF и сессий, как у API без cookie.
 */
@TestConfiguration
@EnableMethodSecurity
public class WebMvcSecurityTestConfig {

  public static final Instant NOW = Instant.parse("2026-11-01T09:00:00Z");

  @Bean
  SecurityFilterChain testSecurityFilterChain(HttpSecurity http) throws Exception {
    return http.csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
        .build();
  }

  @Bean
  Clock clock() {
    return Clock.fixed(NOW, ZoneOffset.UTC);
  }
}
