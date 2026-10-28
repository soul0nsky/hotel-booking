package ru.mifi.hotelbooking.hotel.support;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** «Сегодня» интеграционных тестов — 2026-11-01, независимо от дня запуска. */
@TestConfiguration
public class FixedClockTestConfig {

  public static final LocalDate TODAY = LocalDate.of(2026, 11, 1);
  public static final Instant NOW = Instant.parse("2026-11-01T09:00:00Z");

  @Bean
  @Primary
  Clock fixedClock() {
    return Clock.fixed(NOW, ZoneOffset.UTC);
  }
}
