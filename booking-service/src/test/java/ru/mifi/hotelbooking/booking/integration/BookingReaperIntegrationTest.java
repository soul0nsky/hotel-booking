package ru.mifi.hotelbooking.booking.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.support.TestJwt;

/**
 * Reaper (ADR-004, docs/saga.md §«Reaper»): метод вызывается напрямую, расписание в тестах
 * выключено ({@code booking.reaper.enabled=false}), время двигает {@code MutableClock}.
 */
class BookingReaperIntegrationTest extends BookingSagaTestBase {

  private static final long ROOM_ID = 7L;

  @Test
  @DisplayName("Release не прошёл (5xx) → hotel_released = false; reaper повторяет release → true")
  void reap_releaseFailedInSaga_retriesReleaseAndMarksReleased() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    stubConfirm(ROOM_ID, errorJson(409, "ROOM_ALREADY_BOOKED"));
    stubRelease(ROOM_ID, aResponse().withStatus(500));
    postBooking(alice, manualBody(UUID.randomUUID(), ROOM_ID)).andExpect(status().isConflict());
    Booking cancelled = onlyBooking();
    assertThat(cancelled.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(cancelled.isHotelReleased()).isFalse();
    assertThat(releaseCalls(ROOM_ID)).isEqualTo(3);
    stubRelease(ROOM_ID, reservation("RELEASED"));

    // when
    reaper.reap();

    // then
    assertThat(onlyBooking().isHotelReleased()).isTrue();
    assertThat(releaseCalls(ROOM_ID)).isEqualTo(4);
    HOTEL.verify(
        postRequestedFor(urlPathEqualTo(releasePath(ROOM_ID)))
            .withRequestBody(
                equalToJson(
                    "{\"bookingId\":%d,\"requestId\":\"%d:7\"}"
                        .formatted(cancelled.getId(), cancelled.getId()))));
  }

  @Test
  @DisplayName("Release снова не прошёл → hotel_released остаётся false до следующего прохода")
  void reap_releaseStillFails_keepsUnreleased() {
    // given
    User alice = user("alice", Role.USER);
    Booking booking = saveBooking(alice, BookingStatus.CANCELLED, ROOM_ID);
    stubRelease(ROOM_ID, aResponse().withStatus(503));

    // when
    reaper.reap();

    // then
    assertThat(bookingRepository.findById(booking.getId()).orElseThrow().isHotelReleased())
        .isFalse();
    assertThat(releaseCalls(ROOM_ID)).isEqualTo(3);
  }

  @Test
  @DisplayName("PENDING старше 1 мин → reaper отменяет и снимает блокировку; свежий не трогает")
  void reap_stalePending_cancelledAndReleased_freshKept() {
    // given
    User alice = user("alice", Role.USER);
    Booking stale = saveBooking(alice, BookingStatus.PENDING, ROOM_ID);
    clock.advance(Duration.ofSeconds(61));
    Booking fresh = saveBooking(alice, BookingStatus.PENDING, 8L);
    stubRelease(ROOM_ID, reservation("RELEASED"));

    // when
    reaper.reap();

    // then
    Booking reaped = bookingRepository.findById(stale.getId()).orElseThrow();
    assertThat(reaped.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(reaped.isHotelReleased()).isTrue();
    assertThat(reaped.getUpdatedAt()).isEqualTo(clock.instant());
    HOTEL.verify(
        1,
        postRequestedFor(urlPathEqualTo(releasePath(ROOM_ID)))
            .withRequestBody(
                equalToJson(
                    "{\"bookingId\":%d,\"requestId\":\"%d:7\"}"
                        .formatted(stale.getId(), stale.getId()))));
    Booking kept = bookingRepository.findById(fresh.getId()).orElseThrow();
    assertThat(kept.getStatus()).isEqualTo(BookingStatus.PENDING);
    assertThat(releaseCalls(8L)).isZero();
  }

  @Test
  @DisplayName(
      "Зависший PENDING автоподбора без номера → CANCELLED, hotel_released без вызова Hotel")
  void reap_stalePendingWithoutRoom_cancelledWithoutHotelCall() {
    // given
    User alice = user("alice", Role.USER);
    Booking stale = saveBooking(alice, BookingStatus.PENDING, null);
    clock.advance(Duration.ofMinutes(2));

    // when
    reaper.reap();

    // then
    Booking reaped = bookingRepository.findById(stale.getId()).orElseThrow();
    assertThat(reaped.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(reaped.isHotelReleased()).isTrue();
    assertThat(HOTEL.getAllServeEvents()).isEmpty();
  }

  @Test
  @DisplayName(
      "Гонка с reaper: отменил бронь во время confirm, confirm успешен → сага release, 503")
  void createBooking_reaperCancelsDuringConfirm_sagaReleasesAnd503() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    CountDownLatch confirmReceived = new CountDownLatch(1);
    ON_HOTEL_REQUEST.set(
        event -> {
          if (event.getRequest().getUrl().endsWith("/confirm-availability")) {
            confirmReceived.countDown();
          }
        });
    stubConfirm(ROOM_ID, reservation("ACTIVE").withFixedDelay(1_500));
    stubRelease(ROOM_ID, reservation("RELEASED"));
    ExecutorService executor = Executors.newSingleThreadExecutor();

    // when
    MvcResult result;
    try {
      Future<MvcResult> saga =
          executor.submit(
              () -> postBooking(alice, manualBody(UUID.randomUUID(), ROOM_ID)).andReturn());
      assertThat(confirmReceived.await(5, TimeUnit.SECONDS)).isTrue();
      clock.advance(Duration.ofMinutes(2));
      reaper.reap();
      assertThat(onlyBooking().getStatus()).isEqualTo(BookingStatus.CANCELLED);
      result = saga.get(10, TimeUnit.SECONDS);
    } finally {
      executor.shutdownNow();
    }

    // then
    assertThat(result.getResponse().getStatus()).isEqualTo(503);
    assertThat(result.getResponse().getContentAsString()).contains("\"HOTEL_UNAVAILABLE\"");
    Booking booking = onlyBooking();
    assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(booking.isHotelReleased()).isTrue();
    assertThat(releaseCalls(ROOM_ID)).as("reaper и сага").isEqualTo(2);
  }

  @Test
  @DisplayName(
      "Release получил 409 (ключ чужой брони) → hotel_released = true, без вечного повтора")
  void reap_releaseRejectedWith409_marksReleasedAndStopsRetrying() {
    // given
    User alice = user("alice", Role.USER);
    Booking booking = saveBooking(alice, BookingStatus.CANCELLED, ROOM_ID);
    stubRelease(ROOM_ID, errorJson(409, "ROOM_ALREADY_BOOKED"));

    // when
    reaper.reap();
    reaper.reap();

    // then
    assertThat(bookingRepository.findById(booking.getId()).orElseThrow().isHotelReleased())
        .isTrue();
    assertThat(releaseCalls(ROOM_ID)).as("409 не ретраится, второй проход Hotel не зовёт").isOne();
  }

  @Test
  @DisplayName("Reaper не трогает CONFIRMED и уже освобождённые CANCELLED")
  void reap_confirmedAndReleased_untouched() {
    // given
    User alice = user("alice", Role.USER);
    Booking confirmed = saveBooking(alice, BookingStatus.CONFIRMED, ROOM_ID);
    Booking released = saveBooking(alice, BookingStatus.CANCELLED, ROOM_ID);
    released.setHotelReleased(true);
    bookingRepository.saveAndFlush(released);
    clock.advance(Duration.ofHours(1));

    // when
    reaper.reap();

    // then
    assertThat(bookingRepository.findById(confirmed.getId()).orElseThrow().getStatus())
        .isEqualTo(BookingStatus.CONFIRMED);
    assertThat(HOTEL.getAllServeEvents()).isEmpty();
  }

  @Test
  @DisplayName("Отменённая сагой бронь видна клиенту в истории со статусом CANCELLED")
  void getBooking_afterReaperCancel_showsCancelled() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    Booking stale = saveBooking(alice, BookingStatus.PENDING, null);
    clock.advance(Duration.ofMinutes(2));
    reaper.reap();

    // when
    var result =
        mockMvc.perform(
            MockMvcRequestBuilders.get("/api/bookings/{id}", stale.getId())
                .with(TestJwt.user(alice.getId())));

    // then
    result.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
  }

  private Booking saveBooking(User user, BookingStatus status, Long roomId) {
    Booking booking = new Booking();
    booking.setUserId(user.getId());
    booking.setRoomId(roomId);
    booking.setStartDate(LocalDate.parse("2026-11-07"));
    booking.setEndDate(LocalDate.parse("2026-11-09"));
    booking.setStatus(status);
    booking.setRequestId(UUID.randomUUID());
    return bookingRepository.saveAndFlush(booking);
  }
}
