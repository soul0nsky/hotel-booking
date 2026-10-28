package ru.mifi.hotelbooking.hotel.entity;

import jakarta.persistence.PrePersist;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Ставит {@code createdAt} от бина {@link Clock}: DEFAULT в DDL не срабатывает, потому что
 * Hibernate вставляет NULL явно. Hibernate берёт слушатель из контекста Spring
 * (SpringBeanContainer).
 */
@Component
@RequiredArgsConstructor
public class CreatedAtListener {

  private final Clock clock;

  @PrePersist
  public void setCreatedAt(Object entity) {
    if (entity instanceof CreatedAtAware aware && aware.getCreatedAt() == null) {
      aware.setCreatedAt(clock.instant());
    }
  }
}
