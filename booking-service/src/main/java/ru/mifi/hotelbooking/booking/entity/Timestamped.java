package ru.mifi.hotelbooking.booking.entity;

import java.time.Instant;

/** Сущность, чьи моменты создания и изменения выставляет {@link TimestampListener}. */
public interface Timestamped {

  void onCreate(Instant now);

  default void onUpdate(Instant now) {}
}
