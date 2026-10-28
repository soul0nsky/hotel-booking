package ru.mifi.hotelbooking.hotel.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "hotels")
@EntityListeners(CreatedAtListener.class)
@Getter
@Setter
@NoArgsConstructor
public class Hotel implements CreatedAtAware {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, length = 200)
  private String name;

  @Column(nullable = false, length = 500)
  private String address;

  @Column(nullable = false, length = 100)
  private String city;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;
}
