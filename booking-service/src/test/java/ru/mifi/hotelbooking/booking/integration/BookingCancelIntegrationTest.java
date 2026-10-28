package ru.mifi.hotelbooking.booking.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.support.TestJwt;

/** {@code DELETE /api/bookings/{id}}: api-booking.md §«GET/DELETE», ADR-004, ADR-007. */
class BookingCancelIntegrationTest extends BookingSagaTestBase {

  private static final long ROOM_ID = 7L;
  private static final LocalDate TODAY = LocalDate.parse("2026-10-28");

  @Test
  @DisplayName("PENDING → 409 BOOKING_IN_PROGRESS, бронь не меняется, Hotel не вызывается")
  void cancel_pending_returns409InProgress() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    Booking pending = saveBooking(alice, BookingStatus.PENDING, START);

    // when
    var result = cancel(pending, TestJwt.user(alice.getId()));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("BOOKING_IN_PROGRESS"));
    assertThat(reload(pending).getStatus()).isEqualTo(BookingStatus.PENDING);
    assertThat(HOTEL.getAllServeEvents()).isEmpty();
  }

  @Test
  @DisplayName("CANCELLED → 200 без изменений: updatedAt тот же, release не вызывается")
  void cancel_alreadyCancelled_returns200Unchanged() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    Booking cancelled = saveBooking(alice, BookingStatus.CANCELLED, START);
    Instant updatedAt = reload(cancelled).getUpdatedAt();
    clock.advance(Duration.ofMinutes(5));

    // when
    var result = cancel(cancelled, TestJwt.user(alice.getId()));

    // then
    result.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    assertThat(reload(cancelled).getUpdatedAt()).isEqualTo(updatedAt);
    assertThat(HOTEL.getAllServeEvents()).isEmpty();
  }

  @Test
  @DisplayName("CONFIRMED с startDate <= сегодня → 409 BOOKING_ALREADY_STARTED, бронь CONFIRMED")
  void cancel_startedConfirmed_returns409AlreadyStarted() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    Booking past = saveBooking(alice, BookingStatus.CONFIRMED, TODAY.minusDays(5));
    Booking today = saveBooking(alice, BookingStatus.CONFIRMED, TODAY);

    // when
    var pastResult = cancel(past, TestJwt.user(alice.getId()));
    var todayResult = cancel(today, TestJwt.user(alice.getId()));

    // then
    pastResult
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("BOOKING_ALREADY_STARTED"));
    todayResult
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("BOOKING_ALREADY_STARTED"));
    assertThat(reload(past).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    assertThat(reload(today).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    assertThat(HOTEL.getAllServeEvents()).isEmpty();
  }

  @Test
  @DisplayName("Будущая CONFIRMED → 200 CANCELLED, release с ключом попытки, hotel_released = true")
  void cancel_futureConfirmed_cancelsAndReleases() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    Booking confirmed = saveBooking(alice, BookingStatus.CONFIRMED, TODAY.plusDays(1));
    stubRelease(ROOM_ID, reservation("RELEASED"));

    // when
    var result = cancel(confirmed, TestJwt.user(alice.getId()));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(confirmed.getId()))
        .andExpect(jsonPath("$.status").value("CANCELLED"));
    Booking reloaded = reload(confirmed);
    assertThat(reloaded.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(reloaded.isHotelReleased()).isTrue();
    HOTEL.verify(
        1,
        postRequestedFor(urlPathEqualTo(releasePath(ROOM_ID)))
            .withRequestBody(
                equalToJson(
                    "{\"bookingId\":%d,\"requestId\":\"%d:7\"}"
                        .formatted(confirmed.getId(), confirmed.getId()))));
  }

  @Test
  @DisplayName(
      "Будущая CONFIRMED, Hotel недоступен → всё равно 200 CANCELLED, hotel_released = false")
  void cancel_futureConfirmedReleaseFails_returns200AndLeavesForReaper() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    Booking confirmed = saveBooking(alice, BookingStatus.CONFIRMED, START);
    stubRelease(ROOM_ID, aResponse().withStatus(500));

    // when
    var result = cancel(confirmed, TestJwt.user(alice.getId()));

    // then
    result.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    Booking reloaded = reload(confirmed);
    assertThat(reloaded.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(reloaded.isHotelReleased()).isFalse();
  }

  @Test
  @DisplayName("Чужая бронь для USER → 404 BOOKING_NOT_FOUND, бронь не меняется")
  void cancel_foreignBookingAsUser_returns404() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    User bob = user("bob", Role.USER);
    Booking alices = saveBooking(alice, BookingStatus.CONFIRMED, START);

    // when
    var result = cancel(alices, TestJwt.user(bob.getId()));

    // then
    result
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error").value("BOOKING_NOT_FOUND"));
    assertThat(reload(alices).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    assertThat(HOTEL.getAllServeEvents()).isEmpty();
  }

  @Test
  @DisplayName("ADMIN отменяет чужую будущую бронь → 200 CANCELLED + release")
  void cancel_foreignBookingAsAdmin_cancels() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    User admin = user("root", Role.ADMIN);
    Booking alices = saveBooking(alice, BookingStatus.CONFIRMED, START);
    stubRelease(ROOM_ID, reservation("RELEASED"));

    // when
    var result = cancel(alices, TestJwt.admin(admin.getId()));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.userId").value(alice.getId()))
        .andExpect(jsonPath("$.status").value("CANCELLED"));
    assertThat(reload(alices).isHotelReleased()).isTrue();
    assertThat(releaseCalls(ROOM_ID)).isEqualTo(1);
  }

  @Test
  @DisplayName("Несуществующая бронь → 404 BOOKING_NOT_FOUND и для ADMIN")
  void cancel_missingBooking_returns404() throws Exception {
    // given
    User admin = user("root", Role.ADMIN);

    // when
    var result =
        mockMvc.perform(delete("/api/bookings/{id}", 999_999).with(TestJwt.admin(admin.getId())));

    // then
    result
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error").value("BOOKING_NOT_FOUND"));
  }

  private ResultActions cancel(Booking booking, RequestPostProcessor token) throws Exception {
    return mockMvc.perform(delete("/api/bookings/{id}", booking.getId()).with(token));
  }

  private Booking reload(Booking booking) {
    return bookingRepository.findById(booking.getId()).orElseThrow();
  }

  private Booking saveBooking(User user, BookingStatus status, LocalDate startDate) {
    Booking booking = new Booking();
    booking.setUserId(user.getId());
    booking.setRoomId(ROOM_ID);
    booking.setStartDate(startDate);
    booking.setEndDate(startDate.plusDays(2));
    booking.setStatus(status);
    booking.setRequestId(UUID.randomUUID());
    return bookingRepository.saveAndFlush(booking);
  }
}
