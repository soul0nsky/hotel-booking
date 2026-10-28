package ru.mifi.hotelbooking.booking.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

class ReaperConfigTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner().withUserConfiguration(ReaperConfig.class);

  @Test
  @DisplayName("booking.reaper.enabled=true — @Scheduled обрабатывается, свойства привязаны")
  void reaperEnabled_schedulingOn() {
    // given
    var enabled =
        runner.withPropertyValues(
            "booking.reaper.enabled=true",
            "booking.reaper.interval=30s",
            "booking.reaper.pending-timeout=1m");

    // when / then
    enabled.run(
        context -> {
          assertThat(context).hasSingleBean(ScheduledAnnotationBeanPostProcessor.class);
          ReaperProperties properties = context.getBean(ReaperProperties.class);
          assertThat(properties.interval()).hasSeconds(30);
          assertThat(properties.pendingTimeout()).hasMinutes(1);
        });
  }

  @Test
  @DisplayName(
      "booking.reaper.enabled=false — расписания нет, бин свойств есть (reaper зовут тесты)")
  void reaperDisabled_schedulingOff() {
    // given
    var disabled = runner.withPropertyValues("booking.reaper.enabled=false");

    // when / then
    disabled.run(
        context -> {
          assertThat(context).doesNotHaveBean(ScheduledAnnotationBeanPostProcessor.class);
          assertThat(context.getBean(ReaperProperties.class).pendingTimeout()).hasMinutes(1);
        });
  }
}
