package ru.mifi.hotelbooking.booking.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;

/** Автоподбор: api-booking.md §«Автоподбор» по пунктам. */
class BookingAutoSelectIntegrationTest extends BookingSagaTestBase {

  @Test
  @DisplayName("Первый номер 409, второй 200 → CONFIRMED со вторым roomId, release не нужен")
  void autoSelect_firstConflictSecondOk_confirmedWithSecondRoom() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    stubRecommend(rooms(11, 12, 13));
    stubConfirm(11, errorJson(409, "ROOM_ALREADY_BOOKED"));
    stubConfirm(12, reservation("ACTIVE"));

    // when
    var result = postBooking(alice, autoSelectBody(UUID.randomUUID()));

    // then
    result
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.roomId").value(12))
        .andExpect(jsonPath("$.status").value("CONFIRMED"));
    Booking booking = onlyBooking();
    assertThat(booking.getRoomId()).isEqualTo(12L);
    assertThat(confirmCalls(11)).isEqualTo(1);
    assertThat(confirmCalls(12)).isEqualTo(1);
    assertThat(confirmCalls(13)).isZero();
    assertThat(releaseCalls(11) + releaseCalls(12)).isZero();
    HOTEL.verify(
        getRequestedFor(urlPathEqualTo(RECOMMEND_PATH))
            .withQueryParam("startDate", equalTo("2026-11-07"))
            .withQueryParam("endDate", equalTo("2026-11-09"))
            .withQueryParam("hotelId", equalTo("1")));
  }

  @Test
  @DisplayName("Все 3 попытки 409/404 (из 4 рекомендованных) → CANCELLED, 409 NO_ROOMS_AVAILABLE")
  void autoSelect_allAttemptsRejected_cancelledNoRoomsAvailable() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    stubRecommend(rooms(11, 12, 13, 14));
    stubConfirm(11, errorJson(409, "ROOM_ALREADY_BOOKED"));
    stubConfirm(12, errorJson(404, "ROOM_NOT_FOUND"));
    stubConfirm(13, errorJson(409, "ROOM_UNAVAILABLE"));
    stubConfirm(14, reservation("ACTIVE"));

    // when
    var result = postBooking(alice, autoSelectBody(UUID.randomUUID()));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("NO_ROOMS_AVAILABLE"));
    assertThat(confirmCalls(14)).as("не больше трёх попыток").isZero();
    Booking booking = onlyBooking();
    assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(booking.isHotelReleased()).as("блокировки после 409/404 нет").isTrue();
  }

  @Test
  @DisplayName("Сбой Hotel на первом номере → перебор прекращён, release этой попытки, 503")
  void autoSelect_hotelFailsOnFirstRoom_stopsReleasesAnd503() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    stubRecommend(rooms(11, 12));
    stubConfirm(11, aResponse().withStatus(503));
    stubConfirm(12, reservation("ACTIVE"));
    stubRelease(11, reservation("RELEASED"));

    // when
    var result = postBooking(alice, autoSelectBody(UUID.randomUUID()));

    // then
    result
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.error").value("HOTEL_UNAVAILABLE"));
    assertThat(confirmCalls(11)).isEqualTo(3);
    assertThat(confirmCalls(12)).isZero();
    assertThat(releaseCalls(11)).isEqualTo(1);
    Booking booking = onlyBooking();
    assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(booking.getRoomId()).isEqualTo(11L);
    assertThat(booking.isHotelReleased()).isTrue();
  }

  @Test
  @DisplayName("Сбой на номере и неуспешный release → hotel_released = false, room_id этой попытки")
  void autoSelect_failureAndReleaseFails_keepsRoomForReaper() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    stubRecommend(rooms(11, 12));
    stubConfirm(11, errorJson(409, "ROOM_ALREADY_BOOKED"));
    stubConfirm(12, aResponse().withStatus(500));
    stubRelease(12, aResponse().withStatus(500));

    // when
    var result = postBooking(alice, autoSelectBody(UUID.randomUUID()));

    // then
    result.andExpect(status().isServiceUnavailable());
    Booking booking = onlyBooking();
    assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(booking.getRoomId()).isEqualTo(12L);
    assertThat(booking.isHotelReleased()).isFalse();
    assertThat(releaseCalls(12)).isEqualTo(3);
  }

  @Test
  @DisplayName("Пустой recommend → CANCELLED с room_id = NULL, 409 NO_ROOMS_AVAILABLE")
  void autoSelect_emptyRecommendation_cancelledNoRoomsAvailable() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    stubRecommend(rooms());

    // when
    var result = postBooking(alice, autoSelectBody(UUID.randomUUID()));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("NO_ROOMS_AVAILABLE"));
    Booking booking = onlyBooking();
    assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(booking.getRoomId()).isNull();
    assertThat(booking.isHotelReleased()).isTrue();
  }

  @Test
  @DisplayName("Сбой recommend → CANCELLED без номера, release не вызывается, 503")
  void autoSelect_recommendFails_cancelledWith503() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    stubRecommend(aResponse().withStatus(500));

    // when
    var result = postBooking(alice, autoSelectBody(UUID.randomUUID()));

    // then
    result
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.error").value("HOTEL_UNAVAILABLE"));
    Booking booking = onlyBooking();
    assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(booking.getRoomId()).isNull();
    assertThat(booking.isHotelReleased()).isTrue();
    assertThat(HOTEL.findAll(getRequestedFor(urlPathEqualTo(RECOMMEND_PATH)))).hasSize(3);
  }

  private static void stubRecommend(ResponseDefinitionBuilder response) {
    HOTEL.stubFor(get(urlPathEqualTo(RECOMMEND_PATH)).willReturn(response));
  }
}
