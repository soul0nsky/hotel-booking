package ru.mifi.hotelbooking.booking.support;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Фиксированные часы вместо {@code Clock.systemDefaultZone()}. */
@TestConfiguration
public class FixedClockConfig {

  public static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");

  @Bean
  @Primary
  public Clock testClock() {
    return Clock.fixed(NOW, ZoneOffset.UTC);
  }
}
