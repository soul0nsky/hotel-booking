package ru.mifi.hotelbooking.booking.support;

import java.time.Instant;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

/**
 * Включает {@code @PreAuthorize} в тестах, пока в прод-коде нет {@code @EnableMethodSecurity}
 * (T-004), и фиксирует часы.
 */
@TestConfiguration
@EnableMethodSecurity
@Import(FixedClockConfig.class)
public class TestSecurityConfig {

  public static final Instant NOW = FixedClockConfig.NOW;
}
