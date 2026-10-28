package ru.mifi.hotelbooking.booking.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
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

  /** Ключ идемпотентности: пара {@code (user_id, request_id)} уникальна в схеме. */
  Optional<Booking> findByUserIdAndRequestId(Long userId, UUID requestId);

  /** Зависшие брони для reaper: пачкой, чтобы один тик не тянул всю таблицу. */
  List<Booking> findTop100ByStatusAndUpdatedAtBeforeOrderByIdAsc(
      BookingStatus status, Instant updatedBefore);

  /** Отменённые брони, чью резервацию Hotel ещё не подтвердил снятой. */
  List<Booking> findTop100ByStatusAndHotelReleasedFalseOrderByIdAsc(BookingStatus status);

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

  /** Автоподбор: номер текущей попытки, пока бронь PENDING (reaper мог её уже отменить). */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update Booking b set b.roomId = :roomId, b.updatedAt = :now"
          + " where b.id = :id and b.status = :pending")
  int assignRoom(
      @Param("id") Long id,
      @Param("roomId") Long roomId,
      @Param("pending") BookingStatus pending,
      @Param("now") Instant now);

  /**
   * {@code PENDING → CANCELLED} саги с явным {@code hotel_released}: {@code true}, когда блокировки
   * в Hotel заведомо нет и release не нужен.
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update Booking b set b.status = :cancelled, b.hotelReleased = :released, b.updatedAt = :now"
          + " where b.id = :id and b.status = :pending")
  int cancelPending(
      @Param("id") Long id,
      @Param("released") boolean released,
      @Param("pending") BookingStatus pending,
      @Param("cancelled") BookingStatus cancelled,
      @Param("now") Instant now);

  /**
   * {@code PENDING → CANCELLED} reaper-а: бронь, которую сага тронула после выборки (сменила номер
   * автоподбора), не отменяется — иначе reaper снял бы блокировку не того номера.
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update Booking b set b.status = :cancelled, b.updatedAt = :now"
          + " where b.id = :id and b.status = :pending and b.updatedAt < :updatedBefore")
  int cancelStalePending(
      @Param("id") Long id,
      @Param("pending") BookingStatus pending,
      @Param("cancelled") BookingStatus cancelled,
      @Param("updatedBefore") Instant updatedBefore,
      @Param("now") Instant now);

  /** Hotel подтвердил, что ACTIVE-резервации у брони нет; {@code updated_at} не меняется. */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("update Booking b set b.hotelReleased = true where b.id = :id")
  int markHotelReleased(@Param("id") Long id);
}
