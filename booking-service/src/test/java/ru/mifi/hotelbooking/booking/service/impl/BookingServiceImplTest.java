package ru.mifi.hotelbooking.booking.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import ru.mifi.hotelbooking.booking.dto.CreateBookingRequest;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.mapper.BookingMapper;
import ru.mifi.hotelbooking.booking.service.BookingCreation;
import ru.mifi.hotelbooking.booking.support.FixedClockConfig;

/**
 * Ветки идемпотентности, которые в интеграционном тесте зависят от того, чей поток успеет первым.
 */
@ExtendWith(MockitoExtension.class)
class BookingServiceImplTest {

  private static final UUID REQUEST_ID = UUID.fromString("00000000-0000-0000-0000-000000000042");
  private static final CreateBookingRequest REQUEST =
      new CreateBookingRequest(
          REQUEST_ID,
          7L,
          false,
          null,
          LocalDate.parse("2026-11-07"),
          LocalDate.parse("2026-11-09"));

  @Mock private BookingSteps bookingSteps;
  @Mock private BookingSaga bookingSaga;
  @Mock private ReservationReleaser reservationReleaser;

  private BookingServiceImpl bookingService;

  @BeforeEach
  void setUp() {
    bookingService =
        new BookingServiceImpl(
            bookingSteps,
            bookingSaga,
            reservationReleaser,
            Mappers.getMapper(BookingMapper.class),
            Clock.fixed(FixedClockConfig.NOW, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("Бронь с этим requestId уже есть — возвращается она, сага не запускается")
  void create_existingRequestId_returnsExistingWithoutSaga() {
    // given
    given(bookingSteps.findByRequestId(2L, REQUEST_ID))
        .willReturn(Optional.of(booking(BookingStatus.PENDING)));

    // when
    BookingCreation creation = bookingService.create(2L, REQUEST);

    // then
    assertThat(creation.created()).isFalse();
    assertThat(creation.booking().status()).isEqualTo(BookingStatus.PENDING);
    verifyNoInteractions(bookingSaga);
  }

  @Test
  @DisplayName(
      "Гонка: вставка нарушила UNIQUE — бронь перечитывается отдельным вызовом, ответ-повтор")
  void create_uniqueViolation_rereadsInNewCallAndReturnsRepeat() {
    // given
    given(bookingSteps.findByRequestId(2L, REQUEST_ID))
        .willReturn(Optional.empty(), Optional.of(booking(BookingStatus.CONFIRMED)));
    given(bookingSteps.createPending(2L, REQUEST))
        .willThrow(new DataIntegrityViolationException("uq_bookings_user_request"));

    // when
    BookingCreation creation = bookingService.create(2L, REQUEST);

    // then
    assertThat(creation.created()).isFalse();
    assertThat(creation.booking().id()).isEqualTo(42L);
    verify(bookingSteps, times(2)).findByRequestId(2L, REQUEST_ID);
    verifyNoInteractions(bookingSaga);
  }

  @Test
  @DisplayName(
      "Нарушение целостности не из-за повтора (бронь не нашлась) — исключение не глотается")
  void create_integrityViolationWithoutExisting_rethrows() {
    // given
    given(bookingSteps.findByRequestId(2L, REQUEST_ID)).willReturn(Optional.empty());
    DataIntegrityViolationException violation =
        new DataIntegrityViolationException("fk_bookings_user");
    given(bookingSteps.createPending(2L, REQUEST)).willThrow(violation);

    // when
    var thrown = assertThatThrownBy(() -> bookingService.create(2L, REQUEST));

    // then
    thrown.isSameAs(violation);
    verifyNoInteractions(bookingSaga);
  }

  @Test
  @DisplayName("Новая бронь — сага запускается с зафиксированным PENDING, ответ created = true")
  void create_newRequest_runsSagaOnCommittedPending() {
    // given
    Booking pending = booking(BookingStatus.PENDING);
    given(bookingSteps.findByRequestId(2L, REQUEST_ID)).willReturn(Optional.empty());
    given(bookingSteps.createPending(2L, REQUEST)).willReturn(pending);
    given(bookingSaga.run(any(), any())).willReturn(booking(BookingStatus.CONFIRMED));

    // when
    BookingCreation creation = bookingService.create(2L, REQUEST);

    // then
    assertThat(creation.created()).isTrue();
    assertThat(creation.booking().status()).isEqualTo(BookingStatus.CONFIRMED);
    verify(bookingSaga).run(pending, REQUEST);
  }

  private static Booking booking(BookingStatus status) {
    Booking booking = new Booking();
    booking.setId(42L);
    booking.setUserId(2L);
    booking.setRoomId(7L);
    booking.setStartDate(REQUEST.startDate());
    booking.setEndDate(REQUEST.endDate());
    booking.setStatus(status);
    booking.setRequestId(REQUEST_ID);
    return booking;
  }
}
