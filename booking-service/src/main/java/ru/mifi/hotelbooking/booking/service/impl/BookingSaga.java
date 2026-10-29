package ru.mifi.hotelbooking.booking.service.impl;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import ru.mifi.hotelbooking.booking.client.HotelClientAdapter;
import ru.mifi.hotelbooking.booking.client.dto.RecommendQuery;
import ru.mifi.hotelbooking.booking.client.dto.RoomResponse;
import ru.mifi.hotelbooking.booking.dto.CreateBookingRequest;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.exception.BookingCancelledException;
import ru.mifi.hotelbooking.booking.exception.ErrorCode;
import ru.mifi.hotelbooking.booking.exception.HotelClientException;
import ru.mifi.hotelbooking.booking.exception.HotelUnavailableException;
import ru.mifi.hotelbooking.booking.exception.RoomConflictException;

/**
 * Оркестратор саги бронирования (ADR-004, ADR-005, docs/saga.md §«Исходы POST /api/bookings»). Сам
 * транзакций не открывает: шаги — {@link BookingSteps}, вызовы Hotel — между ними, вне транзакции.
 * На вход получает PENDING, уже зафиксированный в БД, и доводит его до CONFIRMED или CANCELLED.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BookingSaga {

  static final int MAX_AUTO_SELECT_ATTEMPTS = 3;
  static final String HOTEL_UNAVAILABLE_REASON = HotelUnavailableException.MESSAGE;

  private final BookingSteps bookingSteps;
  private final HotelClientAdapter hotelClientAdapter;
  private final ReservationReleaser reservationReleaser;

  /**
   * @return бронь в статусе CONFIRMED
   * @throws BookingCancelledException бронь отменена; код — ответ клиенту
   */
  public Booking run(Booking pending, CreateBookingRequest request) {
    BookingMdc.put(pending);
    try {
      log.info(
          "booking {} PENDING created room={} dates={}..{}",
          pending.getId(),
          request.autoSelect() ? "auto" : pending.getRoomId(),
          pending.getStartDate(),
          pending.getEndDate());
      return request.autoSelect()
          ? bookAutoSelected(pending, request.hotelId())
          : bookChosenRoom(pending);
    } finally {
      BookingMdc.clear();
    }
  }

  /** Ручной выбор: любой отказ — отмена, release вызывается всегда (идемпотентен, ADR-004). */
  private Booking bookChosenRoom(Booking booking) {
    long roomId = booking.getRoomId();
    Attempt attempt = confirm(booking, roomId);
    if (attempt.outcome() == Outcome.CONFIRMED) {
      return completeConfirmed(booking.getId(), roomId);
    }
    cancel(booking.getId(), attempt.reason(), false);
    reservationReleaser.release(booking.getId(), roomId);
    throw BookingCancelledException.of(attempt.code(), booking.getId(), attempt.reason());
  }

  /**
   * Автоподбор: до трёх рекомендованных номеров по порядку Hotel. 409/404 — блокировки не возникло,
   * следующий номер; сбой Hotel — исход попытки неизвестен: перебор прекращается, release именно
   * этой попытки. Так у брони не больше одной возможной ACTIVE-резервации.
   */
  private Booking bookAutoSelected(Booking booking, Long hotelId) {
    List<RoomResponse> rooms = recommendRooms(booking, hotelId);
    int total = Math.min(rooms.size(), MAX_AUTO_SELECT_ATTEMPTS);
    for (int i = 0; i < total; i++) {
      Optional<Booking> confirmed = tryCandidate(booking, rooms.get(i).id(), i + 1, total);
      if (confirmed.isPresent()) {
        return confirmed.get();
      }
    }
    String reason = "no room available for the dates among " + total + " recommended";
    cancel(booking.getId(), reason, true);
    throw BookingCancelledException.of(ErrorCode.NO_ROOMS_AVAILABLE, booking.getId(), reason);
  }

  /** Пусто, если номер отклонён (409/404) и можно пробовать следующий. */
  private Optional<Booking> tryCandidate(Booking booking, long roomId, int attempt, int total) {
    long bookingId = booking.getId();
    if (!bookingSteps.assignRoom(bookingId, roomId)) {
      // reaper отменил бронь между попытками; прошлые попытки получили 409/404 — снимать нечего
      log.warn("booking {} was cancelled during auto-select", bookingId);
      throw BookingCancelledException.of(
          ErrorCode.HOTEL_UNAVAILABLE, bookingId, "booking timed out during room selection");
    }
    log.info("booking {} auto-select attempt {}/{} room={}", bookingId, attempt, total, roomId);
    Attempt result = confirm(booking, roomId);
    if (result.outcome() == Outcome.CONFIRMED) {
      return Optional.of(completeConfirmed(bookingId, roomId));
    }
    if (result.outcome() == Outcome.FAILED) {
      cancel(bookingId, result.reason(), false);
      reservationReleaser.release(bookingId, roomId);
      throw BookingCancelledException.of(result.code(), bookingId, result.reason());
    }
    log.info("booking {} room={} rejected: {}", bookingId, roomId, result.code());
    return Optional.empty();
  }

  private List<RoomResponse> recommendRooms(Booking booking, Long hotelId) {
    long bookingId = booking.getId();
    List<RoomResponse> rooms;
    try {
      rooms =
          hotelClientAdapter.recommend(
              new RecommendQuery(
                  booking.getStartDate(), booking.getEndDate(), hotelId, null, null));
    } catch (HotelUnavailableException | CallNotPermittedException ex) {
      // номер не выбирался (room_id = NULL) — снимать в Hotel нечего
      cancel(bookingId, "recommend failed: " + ex, true);
      throw BookingCancelledException.of(
          ErrorCode.HOTEL_UNAVAILABLE, bookingId, HOTEL_UNAVAILABLE_REASON);
    } catch (HotelClientException ex) {
      cancel(bookingId, "recommend rejected: " + ex.getMessage(), true);
      throw BookingCancelledException.of(ex.getCode(), bookingId, ex.getMessage());
    }
    if (rooms.isEmpty()) {
      String reason = "no free rooms for the dates";
      cancel(bookingId, reason, true);
      throw BookingCancelledException.of(ErrorCode.NO_ROOMS_AVAILABLE, bookingId, reason);
    }
    return rooms;
  }

  /**
   * Hotel подтвердил, но бронь могли успеть отменить (reaper, если сага шла дольше минуты). Отмена
   * сильнее: блокировку снимаем, клиенту 503 — результат он узнает по id брони.
   */
  private Booking completeConfirmed(long bookingId, long roomId) {
    if (bookingSteps.confirm(bookingId)) {
      log.info("booking {} PENDING -> CONFIRMED", bookingId);
      return bookingSteps.get(bookingId);
    }
    log.warn(
        "booking {} was cancelled while Hotel confirmed room={}, releasing", bookingId, roomId);
    reservationReleaser.release(bookingId, roomId);
    throw BookingCancelledException.of(
        ErrorCode.HOTEL_UNAVAILABLE,
        bookingId,
        "booking timed out before Hotel confirmed the room");
  }

  private void cancel(long bookingId, String reason, boolean hotelReleased) {
    if (bookingSteps.cancelPending(bookingId, hotelReleased)) {
      log.info("booking {} PENDING -> CANCELLED reason={}", bookingId, reason);
    } else {
      log.info("booking {} already cancelled by reaper, reason={}", bookingId, reason);
    }
  }

  /** Ответ Hotel на confirm по таблице docs/saga.md §«Исходы POST /api/bookings». */
  private Attempt confirm(Booking booking, long roomId) {
    try {
      hotelClientAdapter.confirm(
          booking.getId(), roomId, booking.getStartDate(), booking.getEndDate());
      return new Attempt(Outcome.CONFIRMED, null, null);
    } catch (RoomConflictException ex) {
      return new Attempt(Outcome.REJECTED, ex.getCode(), ex.getMessage());
    } catch (HotelClientException ex) {
      if (ex.getCode() == ErrorCode.ROOM_NOT_FOUND) {
        return new Attempt(Outcome.REJECTED, ex.getCode(), ex.getMessage());
      }
      // 400/401/403 от Hotel — ошибка конфигурации Booking; маппер уже записал ERROR
      return new Attempt(Outcome.FAILED, ErrorCode.INTERNAL_ERROR, ex.getMessage());
    } catch (HotelUnavailableException ex) {
      return new Attempt(Outcome.FAILED, ErrorCode.HOTEL_UNAVAILABLE, HOTEL_UNAVAILABLE_REASON);
    } catch (CallNotPermittedException ex) {
      log.warn("booking {} confirm not attempted: circuit breaker is open", booking.getId());
      return new Attempt(Outcome.FAILED, ErrorCode.HOTEL_UNAVAILABLE, HOTEL_UNAVAILABLE_REASON);
    } catch (RuntimeException ex) {
      // Исход неизвестен — компенсируем сразу, а не через минуту reaper-ом; клиенту 500.
      log.error("booking {} confirm failed unexpectedly", booking.getId(), ex);
      return new Attempt(Outcome.FAILED, ErrorCode.INTERNAL_ERROR, "unexpected error");
    }
  }

  /**
   * {@code REJECTED} — номер не дал блокировку (409/404); {@code FAILED} — сбой или исход
   * неизвестен.
   */
  private enum Outcome {
    CONFIRMED,
    REJECTED,
    FAILED
  }

  private record Attempt(Outcome outcome, ErrorCode code, String reason) {}
}
