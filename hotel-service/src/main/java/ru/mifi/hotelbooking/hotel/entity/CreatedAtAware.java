package ru.mifi.hotelbooking.hotel.entity;

import java.time.Instant;

public interface CreatedAtAware {

  Instant getCreatedAt();

  void setCreatedAt(Instant createdAt);
}
