package ru.mifi.hotelbooking.booking.support;

import java.time.Instant;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

/**
 * Включает {@code @PreAuthorize} в срезах {@code @WebMvcTest}, которые не поднимают прод-{@code
 * SecurityConfig}, и фиксирует часы. Прод-конфигурацию проверяет {@code SecurityConfigTest} — без
 * этого класса.
 */
@TestConfiguration
@EnableMethodSecurity
@Import(FixedClockConfig.class)
public class TestSecurityConfig {

  public static final Instant NOW = FixedClockConfig.NOW;
}
