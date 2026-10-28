package ru.mifi.hotelbooking.hotel.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

  // единый источник «сейчас»: тесты подменяют бин и получают детерминированные даты
  @Bean
  public Clock clock() {
    return Clock.systemDefaultZone();
  }
}
