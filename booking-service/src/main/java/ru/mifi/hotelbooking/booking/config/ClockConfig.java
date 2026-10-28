package ru.mifi.hotelbooking.booking.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

  /** Единый источник «сейчас» и «сегодня»: тесты подменяют его фиксированными часами. */
  @Bean
  public Clock clock() {
    return Clock.systemDefaultZone();
  }
}
