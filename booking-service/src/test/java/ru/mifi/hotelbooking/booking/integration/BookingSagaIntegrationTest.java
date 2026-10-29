package ru.mifi.hotelbooking.booking.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;

/**
 * Сага с ручным выбором номера: таблица docs/saga.md §«Исходы POST /api/bookings», строка за
 * строкой.
 */
class BookingSagaIntegrationTest extends BookingSagaTestBase {

  private static final long ROOM_ID = 7L;

  @Test
  @DisplayName("PENDING зафиксирован в БД до вызова Hotel: confirm видит его из другого потока")
  void createBooking_pendingCommittedBeforeHotelCall() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    List<BookingStatus> seenByHotel = new CopyOnWriteArrayList<>();
    ON_HOTEL_REQUEST.set(
        event -> {
          if (event.getRequest().getUrl().endsWith("/confirm-availability")) {
            // поток Jetty WireMock, своя транзакция репозитория: видно только закоммиченное
            bookingRepository.findAll().forEach(b -> seenByHotel.add(b.getStatus()));
          }
        });
    stubConfirm(ROOM_ID, reservation("ACTIVE").withFixedDelay(300));

    // when
    var result = postBooking(alice, manualBody(UUID.randomUUID(), ROOM_ID));

    // then
    result.andExpect(status().isCreated());
    assertThat(seenByHotel).containsExactly(BookingStatus.PENDING);
    assertThat(onlyBooking().getStatus()).isEqualTo(BookingStatus.CONFIRMED);
  }

  @Test
  @DisplayName("Hotel 200 → 201, CONFIRMED, Location; confirm с ключом <bookingId>:<roomId>")
  void createBooking_hotelConfirms_returns201AndConfirmed() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    UUID requestId = UUID.randomUUID();
    stubConfirm(ROOM_ID, reservation("ACTIVE"));

    // when
    MvcResult result =
        postBooking(alice, manualBody(requestId, ROOM_ID))
            .andExpect(status().isCreated())
            .andReturn();

    // then
    long id = idOf(result);
    assertThat(result.getResponse().getHeader("Location"))
        .isEqualTo("http://localhost/api/bookings/" + id);
    assertThat(result.getResponse().getContentAsString())
        .contains("\"status\":\"CONFIRMED\"", "\"requestId\":\"" + requestId + "\"");
    HOTEL.verify(
        1,
        postRequestedFor(urlPathEqualTo(confirmPath(ROOM_ID)))
            .withRequestBody(
                equalToJson(
                    """
                    {"bookingId":%d,"requestId":"%d:7",
                     "startDate":"2026-11-07","endDate":"2026-11-09"}"""
                        .formatted(id, id))));
    Booking booking = bookingRepository.findById(id).orElseThrow();
    assertThat(booking.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    assertThat(booking.getRoomId()).isEqualTo(ROOM_ID);
    assertThat(booking.isHotelReleased()).isFalse();
    assertThat(releaseCalls(ROOM_ID)).isZero();
  }

  @Test
  @DisplayName("Hotel 409 → CANCELLED, 409 с кодом Hotel, release вызван, hotel_released = true")
  void createBooking_hotelConflict_cancelledWithHotelCodeAndReleased() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    stubConfirm(ROOM_ID, errorJson(409, "ROOM_UNAVAILABLE"));
    stubRelease(ROOM_ID, reservation("RELEASED"));

    // when
    var result = postBooking(alice, manualBody(UUID.randomUUID(), ROOM_ID));

    // then
    Booking booking = onlyBooking();
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("ROOM_UNAVAILABLE"))
        .andExpect(
            jsonPath("$.message")
                .value("Booking " + booking.getId() + " cancelled: Hotel says ROOM_UNAVAILABLE"));
    assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(booking.isHotelReleased()).isTrue();
    assertThat(confirmCalls(ROOM_ID)).isEqualTo(1);
    HOTEL.verify(
        1,
        postRequestedFor(urlPathEqualTo(releasePath(ROOM_ID)))
            .withRequestBody(
                equalToJson(
                    "{\"bookingId\":%d,\"requestId\":\"%d:7\"}"
                        .formatted(booking.getId(), booking.getId()))));
  }

  @Test
  @DisplayName("Hotel 404 ROOM_NOT_FOUND → CANCELLED, 404 ROOM_NOT_FOUND, без ретраев")
  void createBooking_roomNotFound_cancelledWith404() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    stubConfirm(ROOM_ID, errorJson(404, "ROOM_NOT_FOUND"));
    stubRelease(ROOM_ID, errorJson(404, "ROOM_NOT_FOUND"));

    // when
    var result = postBooking(alice, manualBody(UUID.randomUUID(), ROOM_ID));

    // then
    result.andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("ROOM_NOT_FOUND"));
    Booking booking = onlyBooking();
    assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    // 404 на release — номера нет, блокировки нет: hotel_released = true
    assertThat(booking.isHotelReleased()).isTrue();
    assertThat(confirmCalls(ROOM_ID)).isEqualTo(1);
  }

  @Test
  @DisplayName("Hotel 5xx ×3 → 3 попытки confirm, CANCELLED, release, 503 с id брони в message")
  void createBooking_hotelFailsThreeTimes_cancelledAndReleasedWith503() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    stubConfirm(ROOM_ID, aResponse().withStatus(500));
    stubRelease(ROOM_ID, reservation("RELEASED"));

    // when
    var result = postBooking(alice, manualBody(UUID.randomUUID(), ROOM_ID));

    // then
    Booking booking = onlyBooking();
    result
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.error").value("HOTEL_UNAVAILABLE"))
        .andExpect(jsonPath("$.message").value(containsString("Booking " + booking.getId())));
    assertThat(confirmCalls(ROOM_ID)).isEqualTo(3);
    assertThat(releaseCalls(ROOM_ID)).isEqualTo(1);
    assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(booking.isHotelReleased()).isTrue();
  }

  @Test
  @DisplayName(
      "Ответ Hotel дольше read-timeout → CANCELLED, release снимает возможную блокировку, 503")
  void createBooking_hotelTimesOut_cancelledAndReleasedWith503() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    stubConfirm(ROOM_ID, reservation("ACTIVE").withFixedDelay(2_500));
    stubRelease(ROOM_ID, reservation("RELEASED"));

    // when
    var result = postBooking(alice, manualBody(UUID.randomUUID(), ROOM_ID));

    // then
    result
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.error").value("HOTEL_UNAVAILABLE"));
    Booking booking = onlyBooking();
    assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(booking.isHotelReleased()).isTrue();
    assertThat(releaseCalls(ROOM_ID)).isEqualTo(1);
  }

  @Test
  @DisplayName("Breaker OPEN → confirm не вызывается, CANCELLED, release проходит без CB, 503")
  void createBooking_breakerOpen_noConfirmButReleaseAnd503() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    breaker().transitionToOpenState();
    stubConfirm(ROOM_ID, reservation("ACTIVE"));
    stubRelease(ROOM_ID, reservation("RELEASED"));

    // when
    var result = postBooking(alice, manualBody(UUID.randomUUID(), ROOM_ID));

    // then
    result
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.error").value("HOTEL_UNAVAILABLE"));
    assertThat(confirmCalls(ROOM_ID)).isZero();
    assertThat(releaseCalls(ROOM_ID)).isEqualTo(1);
    Booking booking = onlyBooking();
    assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(booking.isHotelReleased()).isTrue();
  }

  @Test
  @DisplayName("Hotel 403 на confirm — ошибка конфигурации: CANCELLED, 500 Unexpected error")
  void createBooking_hotelForbidden_cancelledWith500() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    stubConfirm(ROOM_ID, errorJson(403, "FORBIDDEN"));
    stubRelease(ROOM_ID, reservation("RELEASED"));

    // when
    var result = postBooking(alice, manualBody(UUID.randomUUID(), ROOM_ID));

    // then
    result
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.message").value("Unexpected error"));
    assertThat(confirmCalls(ROOM_ID)).isEqualTo(1);
    assertThat(onlyBooking().getStatus()).isEqualTo(BookingStatus.CANCELLED);
  }

  @Test
  @DisplayName(
      "Повторный POST после отмены сагой — 200 с той же CANCELLED-бронью, Hotel не зовётся")
  void createBooking_repeatAfterCancel_returnsCancelledWithoutSaga() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    UUID requestId = UUID.randomUUID();
    stubConfirm(ROOM_ID, errorJson(409, "ROOM_ALREADY_BOOKED"));
    stubRelease(ROOM_ID, reservation("RELEASED"));
    postBooking(alice, manualBody(requestId, ROOM_ID)).andExpect(status().isConflict());

    // when
    var repeat = postBooking(alice, manualBody(requestId, ROOM_ID));

    // then
    repeat
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(onlyBooking().getId()))
        .andExpect(jsonPath("$.status").value("CANCELLED"))
        .andExpect(header().doesNotExist("Location"));
    assertThat(confirmCalls(ROOM_ID)).isEqualTo(1);
  }
}
