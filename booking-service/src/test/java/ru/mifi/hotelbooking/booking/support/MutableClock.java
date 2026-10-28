package ru.mifi.hotelbooking.booking.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** Часы, которые тест двигает вперёд: «PENDING старше минуты» без ожидания минуты. */
public class MutableClock extends Clock {

  private final Instant start;
  private volatile Instant now;

  public MutableClock(Instant start) {
    this.start = start;
    this.now = start;
  }

  public void advance(Duration duration) {
    now = now.plus(duration);
  }

  public void reset() {
    now = start;
  }

  @Override
  public ZoneId getZone() {
    return ZoneOffset.UTC;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    throw new UnsupportedOperationException("MutableClock is UTC only");
  }

  @Override
  public Instant instant() {
    return now;
  }
}
