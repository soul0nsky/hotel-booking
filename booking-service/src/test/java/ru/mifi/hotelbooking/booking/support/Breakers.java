package ru.mifi.hotelbooking.booking.support;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;

/** Сброс CircuitBreaker между тестами при прод-настройке автоперехода OPEN → HALF_OPEN. */
public final class Breakers {

  private Breakers() {}

  /**
   * {@code reset()} (resilience4j 2.2.0) подменяет состояние, не вызывая хук выхода из OPEN, и
   * таймер прежнего OPEN через {@code wait-duration-in-open-state} досрочно переводит в HALF_OPEN
   * OPEN уже другого теста. {@code transitionToClosedState()} этот хук вызывает и таймер отменяет;
   * {@code reset()} после него обнуляет метрики окна. Доказательство — {@code BreakersTest}.
   */
  public static void resetClosed(CircuitBreaker breaker) {
    breaker.transitionToClosedState();
    breaker.reset();
  }
}
