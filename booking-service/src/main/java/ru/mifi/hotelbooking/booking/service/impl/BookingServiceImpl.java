package ru.mifi.hotelbooking.booking.service.impl;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import ru.mifi.hotelbooking.booking.dto.BookingResponse;
import ru.mifi.hotelbooking.booking.dto.CreateBookingRequest;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.exception.ConflictException;
import ru.mifi.hotelbooking.booking.exception.ErrorCode;
import ru.mifi.hotelbooking.booking.exception.NotFoundException;
import ru.mifi.hotelbooking.booking.mapper.BookingMapper;
import ru.mifi.hotelbooking.booking.security.AuthenticatedUser;
import ru.mifi.hotelbooking.booking.service.BookingCreation;
import ru.mifi.hotelbooking.booking.service.BookingService;

/**
 * Без {@code @Transactional} намеренно: каждый шаг — своя транзакция в {@link BookingSteps}, а
 * вызовы Hotel идут между ними. Общая транзакция скрыла бы PENDING до ответа Hotel (ADR-005).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingServiceImpl implements BookingService {

  private final BookingSteps bookingSteps;
  private final BookingSaga bookingSaga;
  private final ReservationReleaser reservationReleaser;
  private final BookingMapper bookingMapper;
  private final Clock clock;

  @Override
  public BookingCreation create(Long userId, CreateBookingRequest request) {
    Optional<Booking> existing = bookingSteps.findByRequestId(userId, request.requestId());
    if (existing.isPresent()) {
      return repeated(existing.get());
    }
    Booking pending;
    try {
      pending = bookingSteps.createPending(userId, request);
    } catch (DataIntegrityViolationException ex) {
      // Параллельный запрос с тем же ключом вставил бронь первым. Транзакция createPending уже
      // откатана, перечитываем в новой (docs/saga.md §«Идемпотентность»).
      return bookingSteps
          .findByRequestId(userId, request.requestId())
          .map(this::repeated)
          .orElseThrow(() -> ex);
    }
    return new BookingCreation(bookingMapper.toResponse(bookingSaga.run(pending, request)), true);
  }

  @Override
  public BookingResponse cancel(Long id, AuthenticatedUser currentUser) {
    Booking booking =
        bookingSteps.findVisible(id, currentUser).orElseThrow(() -> NotFoundException.booking(id));
    BookingMdc.put(booking);
    try {
      return switch (booking.getStatus()) {
        case CANCELLED -> bookingMapper.toResponse(booking);
        case PENDING ->
            throw new ConflictException(
                ErrorCode.BOOKING_IN_PROGRESS, "Booking " + id + " is still being processed");
        case CONFIRMED -> cancelConfirmed(booking);
      };
    } finally {
      BookingMdc.clear();
    }
  }

  /** Прошлое не переписывается (ADR-007): начавшаяся бронь — история загрузки номера. */
  private BookingResponse cancelConfirmed(Booking booking) {
    Long id = booking.getId();
    if (!booking.getStartDate().isAfter(LocalDate.now(clock))) {
      throw new ConflictException(
          ErrorCode.BOOKING_ALREADY_STARTED,
          "Booking " + id + " started on " + booking.getStartDate() + " and cannot be cancelled");
    }
    if (bookingSteps.cancelConfirmed(id)) {
      log.info("booking {} CONFIRMED -> CANCELLED reason=cancelled by user", id);
      // неуспех release ответ не меняет: hotel_released = false, добирает reaper
      reservationReleaser.release(id, booking.getRoomId());
    }
    return bookingMapper.toResponse(bookingSteps.get(id));
  }

  private BookingCreation repeated(Booking booking) {
    log.info(
        "booking {} repeated requestId={}, status={}",
        booking.getId(),
        booking.getRequestId(),
        booking.getStatus());
    return new BookingCreation(bookingMapper.toResponse(booking), false);
  }
}
