package ru.mifi.hotelbooking.booking.service.impl;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.mifi.hotelbooking.booking.dto.CreateBookingRequest;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.exception.NotFoundException;
import ru.mifi.hotelbooking.booking.repository.BookingRepository;
import ru.mifi.hotelbooking.booking.security.AuthenticatedUser;

/**
 * Локальные транзакции саги (ADR-004, ADR-005): каждый метод — своя транзакция, коммит до возврата.
 * Отдельный бин, а не методы оркестратора: {@code @Transactional} работает только при вызове через
 * прокси, а вызов Hotel обязан идти вне транзакции.
 *
 * <p>Переходы статуса условные ({@code UPDATE … WHERE status = …}): {@code false} — переход
 * проигран (бронь уже сменила статус в параллельном потоке — reaper, повторная отмена).
 */
@Component
@RequiredArgsConstructor
public class BookingSteps {

  private final BookingRepository bookingRepository;
  private final Clock clock;

  @Transactional(readOnly = true)
  public Optional<Booking> findByRequestId(Long userId, UUID requestId) {
    return bookingRepository.findByUserIdAndRequestId(userId, requestId);
  }

  /**
   * Нарушение {@code UNIQUE(user_id, request_id)} вылетает отсюда как {@code
   * DataIntegrityViolationException}, а транзакция уже откатана: перечитывать бронь вызывающий
   * обязан в новой транзакции.
   */
  @Transactional
  public Booking createPending(Long userId, CreateBookingRequest request) {
    Booking booking = new Booking();
    booking.setUserId(userId);
    booking.setRoomId(request.autoSelect() ? null : request.roomId());
    booking.setStartDate(request.startDate());
    booking.setEndDate(request.endDate());
    booking.setStatus(BookingStatus.PENDING);
    booking.setRequestId(request.requestId());
    booking.setHotelReleased(false);
    return bookingRepository.saveAndFlush(booking);
  }

  @Transactional(readOnly = true)
  public Booking get(Long id) {
    return bookingRepository.findById(id).orElseThrow(() -> NotFoundException.booking(id));
  }

  /** Своя бронь; ADMIN — любая. Чужая неотличима от несуществующей. */
  @Transactional(readOnly = true)
  public Optional<Booking> findVisible(Long id, AuthenticatedUser currentUser) {
    return currentUser.admin()
        ? bookingRepository.findById(id)
        : bookingRepository.findByIdAndUserId(id, currentUser.id());
  }

  @Transactional
  public boolean assignRoom(Long id, Long roomId) {
    return bookingRepository.assignRoom(id, roomId, BookingStatus.PENDING, clock.instant()) == 1;
  }

  @Transactional
  public boolean confirm(Long id) {
    return bookingRepository.transitionStatus(
            id, BookingStatus.PENDING, BookingStatus.CONFIRMED, clock.instant())
        == 1;
  }

  /**
   * @param hotelReleased {@code true}, если блокировки в Hotel заведомо нет: номер не выбирался или
   *     все попытки автоподбора получили 409/404.
   */
  @Transactional
  public boolean cancelPending(Long id, boolean hotelReleased) {
    return bookingRepository.cancelPending(
            id, hotelReleased, BookingStatus.PENDING, BookingStatus.CANCELLED, clock.instant())
        == 1;
  }

  @Transactional
  public boolean cancelStalePending(Long id, Instant updatedBefore) {
    return bookingRepository.cancelStalePending(
            id, BookingStatus.PENDING, BookingStatus.CANCELLED, updatedBefore, clock.instant())
        == 1;
  }

  /** {@code hotel_released} уже {@code false} у CONFIRMED: release ещё впереди. */
  @Transactional
  public boolean cancelConfirmed(Long id) {
    return bookingRepository.transitionStatus(
            id, BookingStatus.CONFIRMED, BookingStatus.CANCELLED, clock.instant())
        == 1;
  }

  @Transactional
  public void markHotelReleased(Long id) {
    bookingRepository.markHotelReleased(id);
  }

  @Transactional(readOnly = true)
  public List<Booking> findStalePending(Instant updatedBefore) {
    return bookingRepository.findTop100ByStatusAndUpdatedAtBeforeOrderByIdAsc(
        BookingStatus.PENDING, updatedBefore);
  }

  @Transactional(readOnly = true)
  public List<Booking> findUnreleasedCancelled() {
    return bookingRepository.findTop100ByStatusAndHotelReleasedFalseOrderByIdAsc(
        BookingStatus.CANCELLED);
  }
}
