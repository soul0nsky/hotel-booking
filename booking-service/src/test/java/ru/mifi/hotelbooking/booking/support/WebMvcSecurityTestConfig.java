package ru.mifi.hotelbooking.booking.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import ru.mifi.hotelbooking.booking.security.SecurityErrorHandler;

/**
 * Цепочка безопасности срезов {@code @WebMvcTest} контроллеров: роли проверяет
 * {@code @PreAuthorize}, пользователя подставляет {@code jwt().authorities(...)}, а 401 и 403 пишет
 * тот же {@link SecurityErrorHandler}, что и в проде. Боевая цепочка (ключи, зоны ролей по путям)
 * проверяется в {@code SecurityConfigTest}.
 */
@TestConfiguration
@Import(TestSecurityConfig.class)
public class WebMvcSecurityTestConfig {

  @Bean
  SecurityErrorHandler securityErrorHandler(ObjectMapper objectMapper, Clock clock) {
    return new SecurityErrorHandler(objectMapper, clock);
  }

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
