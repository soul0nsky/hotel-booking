package ru.mifi.hotelbooking.hotel.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.sql.SQLException;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import ru.mifi.hotelbooking.hotel.dto.ConfirmAvailabilityRequest;
import ru.mifi.hotelbooking.hotel.dto.ReleaseRequest;
import ru.mifi.hotelbooking.hotel.dto.ReservationResponse;
import ru.mifi.hotelbooking.hotel.exception.ConflictException;

@ExtendWith(MockitoExtension.class)
class ReservationServiceImplTest {

  private static final LocalDate START = LocalDate.of(2026, 11, 10);
  private static final LocalDate END = LocalDate.of(2026, 11, 12);
  private static final ConfirmAvailabilityRequest CONFIRM =
      new ConfirmAvailabilityRequest(1L, "1:7", START, END);
  private static final ReservationResponse ACTIVE =
      new ReservationResponse(10L, 7L, 1L, "1:7", START, END, "ACTIVE");

  @Mock private ReservationTransactions transactions;

  private ReservationServiceImpl reservationService;

  @BeforeEach
  void setUp() {
    reservationService = new ReservationServiceImpl(transactions);
  }

  @Test
  @DisplayName(
      "Гонка вставок: UNIQUE request_id — повтор в новой транзакции отвечает как на повтор")
  void confirm_requestIdUniqueViolation_retriesInNewTransaction() {
    // given
    given(transactions.confirm(7L, CONFIRM)).willThrow(requestIdViolation()).willReturn(ACTIVE);

    // when
    ReservationResponse response = reservationService.confirmAvailability(7L, CONFIRM);

    // then
    assertThat(response).isEqualTo(ACTIVE);
    verify(transactions, times(2)).confirm(7L, CONFIRM);
  }

  @Test
  @DisplayName("Повтор после UNIQUE находит чужую/снятую резервацию — её 409 уходит клиенту")
  void confirm_retryAfterUniqueViolationConflicts_propagatesConflict() {
    // given
    given(transactions.confirm(7L, CONFIRM))
        .willThrow(requestIdViolation())
        .willThrow(ConflictException.reservationReleased("1:7"));

    // when / then
    assertThatThrownBy(() -> reservationService.confirmAvailability(7L, CONFIRM))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("released");
  }

  @Test
  @DisplayName("Другое нарушение целостности не повторяется и не маскируется")
  void confirm_otherIntegrityViolation_rethrowsWithoutRetry() {
    // given
    var violation =
        new DataIntegrityViolationException("x", new SQLException("CK_RESERVATIONS_DATES"));
    given(transactions.confirm(7L, CONFIRM)).willThrow(violation);

    // when / then
    assertThatThrownBy(() -> reservationService.confirmAvailability(7L, CONFIRM))
        .isSameAs(violation);
    verify(transactions, times(1)).confirm(7L, CONFIRM);
  }

  @Test
  @DisplayName("Повторное нарушение UNIQUE после одного повтора уходит клиенту, цикла нет")
  void confirm_requestIdViolationRepeats_rethrowsAfterOneRetry() {
    // given
    var second = requestIdViolation();
    given(transactions.confirm(7L, CONFIRM)).willThrow(requestIdViolation()).willThrow(second);

    // when / then
    assertThatThrownBy(() -> reservationService.confirmAvailability(7L, CONFIRM)).isSameAs(second);
    verify(transactions, times(2)).confirm(7L, CONFIRM);
  }

  @Test
  @DisplayName("Не дождались блокировки — исключение уходит в обработчик 503 без повтора")
  void release_lockTimeout_propagatesForRoomBusy() {
    // given
    var request = new ReleaseRequest(1L, "1:7");
    given(transactions.release(7L, request)).willThrow(new CannotAcquireLockException("timeout"));

    // when / then
    assertThatThrownBy(() -> reservationService.release(7L, request))
        .isInstanceOf(CannotAcquireLockException.class);
    verify(transactions, times(1)).release(7L, request);
  }

  @Test
  @DisplayName("Гонка вставок «надгробия»: повтор release в новой транзакции")
  void release_requestIdUniqueViolation_retries() {
    // given
    var request = new ReleaseRequest(1L, "1:7");
    var released = new ReservationResponse(11L, 7L, 1L, "1:7", null, null, "RELEASED");
    given(transactions.release(7L, request)).willThrow(requestIdViolation()).willReturn(released);

    // when
    ReservationResponse response = reservationService.release(7L, request);

    // then
    assertThat(response).isEqualTo(released);
  }

  private static DataIntegrityViolationException requestIdViolation() {
    return new DataIntegrityViolationException(
        "dup",
        new SQLException("Unique index or primary key violation: PUBLIC.UQ_RESERVATIONS_REQUEST"));
  }
}
