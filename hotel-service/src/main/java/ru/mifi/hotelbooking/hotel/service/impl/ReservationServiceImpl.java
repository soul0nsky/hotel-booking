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
    CallContext context =
        new CallContext("confirm", roomId, request.bookingId(), request.requestId());
    return withDuplicateKeyRetry(context, () -> transactions.confirm(roomId, request));
  }

  @Override
  public ReservationResponse release(Long roomId, ReleaseRequest request) {
    CallContext context =
        new CallContext("release", roomId, request.bookingId(), request.requestId());
    return withDuplicateKeyRetry(context, () -> transactions.release(roomId, request));
  }

  // гонка вставок с одним ключом: повторная транзакция найдёт резервацию по request_id и ответит
  // как на повтор
  private ReservationResponse withDuplicateKeyRetry(
      CallContext context, Supplier<ReservationResponse> attempt) {
    for (boolean retried = false; ; retried = true) {
      try {
        return attempt.get();
      } catch (NotFoundException ex) {
        context.logInfo("ROOM_NOT_FOUND");
        throw ex;
      } catch (DataIntegrityViolationException ex) {
        if (retried || !ConstraintViolations.isViolated(ex, REQUEST_ID_CONSTRAINT)) {
          throw ex;
        }
        context.logInfo("duplicate request_id, re-reading in new transaction");
      }
    }
  }

  /** Параметры вызова, общие для всех строк лога одной операции. */
  private record CallContext(String step, Long roomId, Long bookingId, String requestId) {

    void logInfo(String outcome) {
      log.info("{} room {} booking {} request {}: {}", step, roomId, bookingId, requestId, outcome);
    }
  }
}
