package ru.mifi.hotelbooking.booking.config;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.core.registry.EntryAddedEvent;
import io.github.resilience4j.core.registry.EntryRemovedEvent;
import io.github.resilience4j.core.registry.EntryReplacedEvent;
import io.github.resilience4j.core.registry.RegistryEventConsumer;
import io.github.resilience4j.retry.Retry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * WARN на каждый ретрай и смену состояния breaker, ERROR на исчерпание попыток (ADR-008): по логу
 * видно число попыток, интервалы между ними и момент открытия breaker.
 */
@Slf4j
@Configuration
public class ResilienceLoggingConfig {

  @Bean
  public RegistryEventConsumer<Retry> retryLogger() {
    return new RegistryEventConsumer<>() {
      @Override
      public void onEntryAddedEvent(EntryAddedEvent<Retry> event) {
        Retry retry = event.getAddedEntry();
        retry
            .getEventPublisher()
            .onRetry(
                e ->
                    log.warn(
                        "retry {}: attempt {} failed ({}), next in {} ms",
                        e.getName(),
                        e.getNumberOfRetryAttempts(),
                        e.getLastThrowable().toString(),
                        e.getWaitInterval().toMillis()))
            .onError(
                e ->
                    log.error(
                        "retry {}: gave up after {} attempts: {}",
                        e.getName(),
                        e.getNumberOfRetryAttempts(),
                        e.getLastThrowable().toString()));
      }

      @Override
      public void onEntryRemovedEvent(EntryRemovedEvent<Retry> event) {}

      @Override
      public void onEntryReplacedEvent(EntryReplacedEvent<Retry> event) {}
    };
  }

  @Bean
  public RegistryEventConsumer<CircuitBreaker> circuitBreakerLogger() {
    return new RegistryEventConsumer<>() {
      @Override
      public void onEntryAddedEvent(EntryAddedEvent<CircuitBreaker> event) {
        event
            .getAddedEntry()
            .getEventPublisher()
            .onStateTransition(
                e ->
                    log.warn(
                        "circuit breaker {}: {}",
                        e.getCircuitBreakerName(),
                        e.getStateTransition()))
            .onCallNotPermitted(
                e -> log.warn("circuit breaker {}: call not permitted", e.getCircuitBreakerName()));
      }

      @Override
      public void onEntryRemovedEvent(EntryRemovedEvent<CircuitBreaker> event) {}

      @Override
      public void onEntryReplacedEvent(EntryReplacedEvent<CircuitBreaker> event) {}
    };
  }
}
