package ru.mifi.hotelbooking.booking.entity;

import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import java.time.Clock;
import lombok.RequiredArgsConstructor;

/**
 * Время берётся из бина {@link Clock}, а не из DEFAULT в DDL: Hibernate вставляет NULL явно, а
 * тестам нужно подменять «сейчас». Экземпляр создаёт Spring через SpringBeanContainer Hibernate.
 */
@RequiredArgsConstructor
public class TimestampListener {

  private final Clock clock;

  @PrePersist
  void prePersist(Object entity) {
    ((Timestamped) entity).onCreate(clock.instant());
  }

  @PreUpdate
  void preUpdate(Object entity) {
    ((Timestamped) entity).onUpdate(clock.instant());
  }
}
