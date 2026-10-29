package ru.mifi.hotelbooking.hotel.service.impl;

import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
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

  // гонка вставок с одним ключом: повторная транзакция найдёт резервацию по request_id и ответит
  // как на повтор
  private ReservationResponse withDuplicateKeyRetry(
      String step,
      Long roomId,
      Long bookingId,
      String requestId,
      Supplier<ReservationResponse> attempt) {
    for (boolean retried = false; ; retried = true) {
      try {
        return attempt.get();
      } catch (NotFoundException ex) {
        log.info(
            "{} room {} booking {} request {}: ROOM_NOT_FOUND", step, roomId, bookingId, requestId);
        throw ex;
      } catch (DataIntegrityViolationException ex) {
        if (retried || !ConstraintViolations.isViolated(ex, REQUEST_ID_CONSTRAINT)) {
          throw ex;
        }
        log.info(
            "{} room {} booking {} request {}: duplicate request_id, re-reading in new transaction",
            step,
            roomId,
            bookingId,
            requestId);
      }
    }
  }
}
