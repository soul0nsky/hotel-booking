package ru.mifi.hotelbooking.booking.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "bookings")
@EntityListeners(TimestampListener.class)
@Getter
@Setter
@NoArgsConstructor
public class Booking implements Timestamped {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  // Id, а не @ManyToOne: брони читаются без пользователя, а лишний join ничего не даёт.
  @Column(name = "user_id", nullable = false, updatable = false)
  private Long userId;

  /** Id номера в БД Hotel; {@code null}, пока автоподбор не выбрал номер. */
  @Column(name = "room_id")
  private Long roomId;

  @Column(name = "start_date", nullable = false)
  private LocalDate startDate;

  @Column(name = "end_date", nullable = false)
  private LocalDate endDate;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(nullable = false, length = 10)
  private BookingStatus status;

  @Column(name = "request_id", nullable = false, updatable = false)
  private UUID requestId;

  @Column(name = "hotel_released", nullable = false)
  private boolean hotelReleased;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Override
  public void onCreate(Instant now) {
    createdAt = now;
    updatedAt = now;
  }

  @Override
  public void onUpdate(Instant now) {
    updatedAt = now;
  }
}
