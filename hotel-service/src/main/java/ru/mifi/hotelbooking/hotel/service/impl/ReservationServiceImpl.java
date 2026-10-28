package ru.mifi.hotelbooking.hotel.service.impl;

import java.util.Locale;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import ru.mifi.hotelbooking.hotel.dto.ConfirmAvailabilityRequest;
import ru.mifi.hotelbooking.hotel.dto.ReleaseRequest;
import ru.mifi.hotelbooking.hotel.dto.ReservationResponse;
import ru.mifi.hotelbooking.hotel.exception.NotFoundException;
import ru.mifi.hotelbooking.hotel.service.ReservationService;

/**
 * Не транзакционен намеренно: каждая попытка — своя транзакция в {@link ReservationTransactions},
 * поэтому повтор после нарушения UNIQUE {@code request_id} идёт в новой транзакции.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReservationServiceImpl implements ReservationService {

  private static final String REQUEST_ID_CONSTRAINT = "UQ_RESERVATIONS_REQUEST";

  private final ReservationTransactions transactions;

  @Override
  public ReservationResponse confirmAvailability(Long roomId, ConfirmAvailabilityRequest request) {
    return withDuplicateKeyRetry(
        "confirm",
        roomId,
        request.bookingId(),
        request.requestId(),
        () -> transactions.confirm(roomId, request));
  }

  @Override
  public ReservationResponse release(Long roomId, ReleaseRequest request) {
    return withDuplicateKeyRetry(
        "release",
        roomId,
        request.bookingId(),
        request.requestId(),
        () -> transactions.release(roomId, request));
  }

  // гонка вставок с одним ключом (п. 6): повторная транзакция найдёт резервацию по request_id и
  // ответит как на повтор (п. 2)
  private ReservationResponse withDuplicateKeyRetry(
      String step,
      Long roomId,
      Long bookingId,
      String requestId,
      Supplier<ReservationResponse> attempt) {
    try {
      return attemptOnceMore(step, roomId, bookingId, requestId, attempt);
    } catch (PessimisticLockingFailureException ex) {
      log.info(
          "{} room {} booking {} request {}: ROOM_BUSY, lock not acquired",
          step,
          roomId,
          bookingId,
          requestId);
      throw ex;
    } catch (NotFoundException ex) {
      log.info(
          "{} room {} booking {} request {}: ROOM_NOT_FOUND", step, roomId, bookingId, requestId);
      throw ex;
    }
  }

  private ReservationResponse attemptOnceMore(
      String step,
      Long roomId,
      Long bookingId,
      String requestId,
      Supplier<ReservationResponse> attempt) {
    try {
      return attempt.get();
    } catch (DataIntegrityViolationException ex) {
      if (!isRequestIdViolation(ex)) {
        throw ex;
      }
      log.info(
          "{} room {} booking {} request {}: duplicate request_id, re-reading in new transaction",
          step,
          roomId,
          bookingId,
          requestId);
      return attempt.get();
    }
  }

  private static boolean isRequestIdViolation(DataIntegrityViolationException ex) {
    String cause = String.valueOf(ex.getMostSpecificCause().getMessage());
    return cause.toUpperCase(Locale.ROOT).contains(REQUEST_ID_CONSTRAINT);
  }
}
