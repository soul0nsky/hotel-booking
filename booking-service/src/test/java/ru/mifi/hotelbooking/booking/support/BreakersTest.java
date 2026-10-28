package ru.mifi.hotelbooking.booking.support;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.internal.SchedulerFactory;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Почему в тестах можно держать прод-значение {@code
 * automatic-transition-from-open-to-half-open-enabled: true} (ревью T-021 F8). Опасен не CLOSED
 * после сброса — переход CLOSED → HALF_OPEN недопустим, и таймер его молча не делает, — а OPEN
 * следующего теста: забытый таймер прежнего OPEN переводит в HALF_OPEN уже его, раньше срока.
 *
 * <p>Таймеры выполняет однопоточный планировщик resilience4j в порядке срока, поэтому задача-метка
 * со сроком между старым и новым таймером выполняется ровно после первого и до второго — без {@code
 * Thread.sleep}.
 */
class BreakersTest {

  private static final Duration OPEN_WAIT = Duration.ofSeconds(1);
  private static final long AWAIT_SECONDS = 10;

  @Test
  @DisplayName(
      "Одного reset() мало: таймер прежнего OPEN досрочно переводит новый OPEN в HALF_OPEN")
  void reset_alone_staleTimerMovesNextOpenToHalfOpen() throws Exception {
    // given
    CircuitBreaker breaker = openedBreaker();

    // when
    CircuitBreaker.State state = stateAfterStaleTimer(breaker, CircuitBreaker::reset);

    // then
    assertThat(state).isEqualTo(CircuitBreaker.State.HALF_OPEN);
  }

  @Test
  @DisplayName(
      "transitionToClosedState() перед reset() отменяет таймер: новый OPEN держится свой срок")
  void resetClosed_cancelsStaleTimer() throws Exception {
    // given
    CircuitBreaker breaker = openedBreaker();

    // when
    CircuitBreaker.State state = stateAfterStaleTimer(breaker, Breakers::resetClosed);

    // then
    assertThat(state).isEqualTo(CircuitBreaker.State.OPEN);
  }

  private static CircuitBreaker openedBreaker() {
    CircuitBreaker breaker =
        CircuitBreaker.of(
            "breakers-test",
            CircuitBreakerConfig.custom()
                .waitDurationInOpenState(OPEN_WAIT)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build());
    breaker.transitionToOpenState();
    return breaker;
  }

  /**
   * Старый таймер (срок {@code t0 + W}) ставится открытием в {@link #openedBreaker()}. Сброс, через
   * {@code W/2} — новое открытие (его таймер — около {@code t0 + 1.5W}), и метка со сроком около
   * {@code t0 + 1.25W}: к её выполнению старый таймер уже отработал, новый — ещё нет.
   */
  private static CircuitBreaker.State stateAfterStaleTimer(
      CircuitBreaker breaker, Consumer<CircuitBreaker> resetter) throws InterruptedException {
    resetter.accept(breaker);
    awaitScheduler(OPEN_WAIT.dividedBy(2));
    breaker.transitionToOpenState();
    awaitScheduler(OPEN_WAIT.multipliedBy(3).dividedBy(4));
    return breaker.getState();
  }

  private static void awaitScheduler(Duration delay) throws InterruptedException {
    CountDownLatch marker = new CountDownLatch(1);
    SchedulerFactory.getInstance()
        .getScheduler()
        .schedule(marker::countDown, delay.toMillis(), TimeUnit.MILLISECONDS);
    assertThat(marker.await(AWAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
  }
}
