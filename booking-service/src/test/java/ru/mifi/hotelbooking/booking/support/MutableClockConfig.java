package ru.mifi.hotelbooking.booking.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * {@link MutableClock} вместо системных часов; старт — тот же момент, что у {@link
 * FixedClockConfig}.
 */
@TestConfiguration
public class MutableClockConfig {

  @Bean
  @Primary
  public MutableClock mutableClock() {
    return new MutableClock(FixedClockConfig.NOW);
  }
}
