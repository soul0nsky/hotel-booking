package ru.mifi.hotelbooking.hotel.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ru.mifi.hotelbooking.hotel.support.Jwts.admin;
import static ru.mifi.hotelbooking.hotel.support.Jwts.user;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import ru.mifi.hotelbooking.hotel.dto.HotelOccupancy;
import ru.mifi.hotelbooking.hotel.dto.HotelStatsResponse;
import ru.mifi.hotelbooking.hotel.dto.OverallStatsResponse;
import ru.mifi.hotelbooking.hotel.dto.RoomRank;
import ru.mifi.hotelbooking.hotel.dto.RoomRef;
import ru.mifi.hotelbooking.hotel.dto.RoomStats;
import ru.mifi.hotelbooking.hotel.exception.BadRequestException;
import ru.mifi.hotelbooking.hotel.exception.NotFoundException;
import ru.mifi.hotelbooking.hotel.service.HotelService;
import ru.mifi.hotelbooking.hotel.service.StatsService;
import ru.mifi.hotelbooking.hotel.support.WebMvcSecurityTestConfig;

@WebMvcTest({HotelStatsController.class, HotelController.class})
@Import(WebMvcSecurityTestConfig.class)
@ActiveProfiles("test")
class HotelStatsControllerTest {

  private static final LocalDate FROM = LocalDate.of(2026, 10, 1);
  private static final LocalDate TO = LocalDate.of(2026, 11, 1);

  @Autowired private MockMvc mockMvc;

  @MockitoBean private StatsService statsService;
  @MockitoBean private HotelService hotelService;

  @Test
  @DisplayName("ADMIN получает статистику отеля; период уходит в сервис")
  void hotelStats_admin_returns200() throws Exception {
    // given
    var stats =
        new HotelStatsResponse(
            2L,
            "Невский берег",
            FROM,
            TO,
            1,
            31,
            5,
            new BigDecimal("0.1613"),
            List.of(new RoomStats(5L, "201", 3, 5, new BigDecimal("0.1613"))),
            List.of(new RoomRef(6L, "202")));
    given(statsService.hotelStats(2L, FROM, TO)).willReturn(stats);

    // when
    var result =
        mockMvc.perform(
            get("/api/hotels/2/stats")
                .param("from", "2026-10-01")
                .param("to", "2026-11-01")
                .with(admin()));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hotelId").value(2))
        .andExpect(jsonPath("$.occupancyRate").value(0.1613))
        .andExpect(jsonPath("$.rooms[0].occupiedNights").value(5))
        .andExpect(jsonPath("$.idleRooms[0].number").value("202"));
  }

  @Test
  @DisplayName("/api/hotels/stats не путается с /api/hotels/{id}: уходит в сводку, без периода")
  void overallStats_admin_routesToLiteralPath() throws Exception {
    // given
    var stats =
        new OverallStatsResponse(
            FROM,
            TO,
            new BigDecimal("0.0500"),
            List.of(new HotelOccupancy(1L, "Отель", 4, new BigDecimal("0.0500"))),
            List.of(new RoomRank(5L, 2L, "201", 3)),
            List.of(new RoomRank(3L, 1L, "103", 0)));
    given(statsService.overallStats(null, null)).willReturn(stats);

    // when
    var result = mockMvc.perform(get("/api/hotels/stats").with(admin()));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalOccupancyRate").value(0.05))
        .andExpect(jsonPath("$.mostBooked[0].roomId").value(5))
        .andExpect(jsonPath("$.leastBooked[0].timesBooked").value(0));
    verify(statsService).overallStats(isNull(), isNull());
    verifyNoInteractions(hotelService);
  }

  @Test
  @DisplayName("USER на статистику: 403 FORBIDDEN")
  void stats_user_returns403() throws Exception {
    // when
    var hotel = mockMvc.perform(get("/api/hotels/2/stats").with(user()));
    var overall = mockMvc.perform(get("/api/hotels/stats").with(user()));

    // then
    hotel.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    overall.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    verifyNoInteractions(statsService);
  }

  @Test
  @DisplayName("Неверный период из сервиса: 400 BAD_REQUEST")
  void hotelStats_invalidPeriod_returns400() throws Exception {
    // given
    given(statsService.hotelStats(any(), any(), any()))
        .willThrow(new BadRequestException("to must be after from"));

    // when
    var result =
        mockMvc.perform(
            get("/api/hotels/2/stats")
                .param("from", "2026-11-01")
                .param("to", "2026-11-01")
                .with(admin()));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
        .andExpect(jsonPath("$.message").value("to must be after from"));
  }

  @Test
  @DisplayName("Дата периода не ISO: 400 BAD_REQUEST")
  void overallStats_malformedDate_returns400() throws Exception {
    // when
    var result =
        mockMvc.perform(get("/api/hotels/stats").param("from", "01.10.2026").with(admin()));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Invalid value for parameter from"));
    verifyNoInteractions(statsService);
  }

  @Test
  @DisplayName("Нет отеля: 404 HOTEL_NOT_FOUND")
  void hotelStats_missingHotel_returns404() throws Exception {
    // given
    given(statsService.hotelStats(any(), any(), any())).willThrow(NotFoundException.hotel(9L));

    // when
    var result = mockMvc.perform(get("/api/hotels/9/stats").with(admin()));

    // then
    result.andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("HOTEL_NOT_FOUND"));
  }
}
