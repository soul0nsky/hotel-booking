package ru.mifi.hotelbooking.booking.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Бин reaper есть всегда (тесты зовут его метод напрямую), а расписание включается только при
 * {@code booking.reaper.enabled=true}: без {@code @EnableScheduling} аннотация {@code @Scheduled}
 * не обрабатывается.
 */
@Configuration
@EnableConfigurationProperties(ReaperProperties.class)
public class ReaperConfig {

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "booking.reaper", name = "enabled", havingValue = "true")
  static class ReaperSchedulingConfig {}
}
