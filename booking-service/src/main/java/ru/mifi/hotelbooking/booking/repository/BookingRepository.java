package ru.mifi.hotelbooking.booking.repository;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;

public interface BookingRepository extends JpaRepository<Booking, Long> {

  Page<Booking> findByUserId(Long userId, Pageable pageable);

  Page<Booking> findByUserIdAndStatus(Long userId, BookingStatus status, Pageable pageable);

  Optional<Booking> findByIdAndUserId(Long id, Long userId);

  boolean existsByUserId(Long userId);

  /**
   * Условный переход статуса: строка меняется, только если бронь всё ещё в {@code from}. Вместо
   * {@code @Version}: в замороженной схеме нет колонки версии, а сага и reaper волны 2 гонятся
   * именно за статус. Возвращает число изменённых строк (0 — переход проигран).
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update Booking b set b.status = :to, b.updatedAt = :now"
          + " where b.id = :id and b.status = :from")
  int transitionStatus(
      @Param("id") Long id,
      @Param("from") BookingStatus from,
      @Param("to") BookingStatus to,
      @Param("now") Instant now);
}
