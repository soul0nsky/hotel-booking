package ru.mifi.hotelbooking.hotel.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ru.mifi.hotelbooking.hotel.support.Jwts.admin;
import static ru.mifi.hotelbooking.hotel.support.Jwts.service;
import static ru.mifi.hotelbooking.hotel.support.Jwts.user;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import ru.mifi.hotelbooking.hotel.dto.ConfirmAvailabilityRequest;
import ru.mifi.hotelbooking.hotel.dto.ReleaseRequest;
import ru.mifi.hotelbooking.hotel.dto.ReservationResponse;
import ru.mifi.hotelbooking.hotel.exception.ConflictException;
import ru.mifi.hotelbooking.hotel.exception.NotFoundException;
import ru.mifi.hotelbooking.hotel.service.ReservationService;
import ru.mifi.hotelbooking.hotel.support.WebMvcSecurityTestConfig;

@WebMvcTest(ReservationController.class)
@Import(WebMvcSecurityTestConfig.class)
@ActiveProfiles("test")
class ReservationControllerTest {

  private static final LocalDate START = LocalDate.of(2026, 11, 10);
  private static final LocalDate END = LocalDate.of(2026, 11, 12);
  private static final String CONFIRM_BODY =
      """
      {"bookingId":1,"requestId":"1:7","startDate":"2026-11-10","endDate":"2026-11-12"}
      """;
  private static final String RELEASE_BODY =
      """
      {"bookingId":1,"requestId":"1:7"}
      """;
  private static final ReservationResponse ACTIVE =
      new ReservationResponse(10L, 7L, 1L, "1:7", START, END, "ACTIVE");

  @Autowired private MockMvc mockMvc;

  @MockitoBean private ReservationService reservationService;

  @Test
  @DisplayName("SERVICE подтверждает доступность: 200 и ReservationResponse по контракту")
  void confirm_service_returns200() throws Exception {
    // given
    given(reservationService.confirmAvailability(eq(7L), any())).willReturn(ACTIVE);

    // when
    var result = mockMvc.perform(confirm(service(), CONFIRM_BODY));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.reservationId").value(10))
        .andExpect(jsonPath("$.roomId").value(7))
        .andExpect(jsonPath("$.bookingId").value(1))
        .andExpect(jsonPath("$.requestId").value("1:7"))
        .andExpect(jsonPath("$.startDate").value("2026-11-10"))
        .andExpect(jsonPath("$.endDate").value("2026-11-12"))
        .andExpect(jsonPath("$.status").value("ACTIVE"));
    verify(reservationService)
        .confirmAvailability(7L, new ConfirmAvailabilityRequest(1L, "1:7", START, END));
  }

  @Test
  @DisplayName("USER на confirm-availability: 403 FORBIDDEN, сервис не вызван")
  void confirm_user_returns403() throws Exception {
    // when
    var result = mockMvc.perform(confirm(user(), CONFIRM_BODY));

    // then
    result
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error").value("FORBIDDEN"))
        .andExpect(jsonPath("$.path").value("/api/rooms/7/confirm-availability"));
    verifyNoInteractions(reservationService);
  }

  @Test
  @DisplayName("ADMIN на confirm-availability и release: 403 — INTERNAL только для SERVICE")
  void internal_admin_returns403() throws Exception {
    // when
    var confirm = mockMvc.perform(confirm(admin(), CONFIRM_BODY));
    var release = mockMvc.perform(release(admin(), RELEASE_BODY));

    // then
    confirm.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    release.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    verifyNoInteractions(reservationService);
  }

  @Test
  @DisplayName("USER на release: 403")
  void release_user_returns403() throws Exception {
    // when
    var result = mockMvc.perform(release(user(), RELEASE_BODY));

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    verifyNoInteractions(reservationService);
  }

  @Test
  @DisplayName("endDate = startDate: 400 VALIDATION_FAILED с полем endDate")
  void confirm_endNotAfterStart_returns400() throws Exception {
    // given
    String body =
        """
        {"bookingId":1,"requestId":"1:7","startDate":"2026-11-10","endDate":"2026-11-10"}
        """;

    // when
    var result = mockMvc.perform(confirm(service(), body));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("endDate"));
    verifyNoInteractions(reservationService);
  }

  @Test
  @DisplayName("Нет bookingId, пустой requestId, нет дат: 400 VALIDATION_FAILED")
  void confirm_missingFields_returns400() throws Exception {
    // when
    var result = mockMvc.perform(confirm(service(), "{\"requestId\":\" \"}"));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(4));
    verifyNoInteractions(reservationService);
  }

  @ParameterizedTest
  @ValueSource(strings = {"abc", "7", "1:", ":7", "1:7:9", "-1:7"})
  @DisplayName(
      "requestId не в формате <bookingId>:<roomId>: 400 VALIDATION_FAILED, сервис не вызван")
  void confirm_malformedAttemptKey_returns400(String key) throws Exception {
    // given
    String body =
        """
        {"bookingId":1,"requestId":"%s","startDate":"2026-12-10","endDate":"2026-12-12"}"""
            .formatted(key);

    // when
    var result = mockMvc.perform(confirm(service(), body));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("requestId"));
    verifyNoInteractions(reservationService);
  }

  @Test
  @DisplayName("requestId длиннее 100 символов в release: 400")
  void release_tooLongRequestId_returns400() throws Exception {
    // given
    String body = "{\"bookingId\":1,\"requestId\":\"%s\"}".formatted("x".repeat(101));

    // when
    var result = mockMvc.perform(release(service(), body));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("requestId"));
  }

  @Test
  @DisplayName(
      "Коды 409 сервиса проходят как есть: ROOM_ALREADY_BOOKED, ROOM_UNAVAILABLE, RELEASED")
  void confirm_conflicts_return409WithCode() throws Exception {
    // given
    given(reservationService.confirmAvailability(eq(7L), any()))
        .willThrow(ConflictException.roomAlreadyBooked(7L, START, END))
        .willThrow(ConflictException.roomUnavailable(7L))
        .willThrow(ConflictException.reservationReleased("1:7"));

    // when
    var booked = mockMvc.perform(confirm(service(), CONFIRM_BODY));
    var unavailable = mockMvc.perform(confirm(service(), CONFIRM_BODY));
    var released = mockMvc.perform(confirm(service(), CONFIRM_BODY));

    // then
    booked
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("ROOM_ALREADY_BOOKED"));
    unavailable
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("ROOM_UNAVAILABLE"));
    released
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("RESERVATION_RELEASED"));
  }

  @Test
  @DisplayName("Нет номера: 404 ROOM_NOT_FOUND")
  void release_missingRoom_returns404() throws Exception {
    // given
    given(reservationService.release(eq(7L), any())).willThrow(NotFoundException.room(7L));

    // when
    var result = mockMvc.perform(release(service(), RELEASE_BODY));

    // then
    result.andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("ROOM_NOT_FOUND"));
  }

  @Test
  @DisplayName("CannotAcquireLockException: 503 ROOM_BUSY и Retry-After: 1")
  void release_lockNotAcquired_returns503() throws Exception {
    // given
    given(reservationService.release(eq(7L), any()))
        .willThrow(new CannotAcquireLockException("lock timeout"));

    // when
    var result = mockMvc.perform(release(service(), RELEASE_BODY));

    // then
    result
        .andExpect(status().isServiceUnavailable())
        .andExpect(header().string("Retry-After", "1"))
        .andExpect(jsonPath("$.error").value("ROOM_BUSY"))
        .andExpect(jsonPath("$.message").value("Room is busy, retry later"));
    verify(reservationService).release(7L, new ReleaseRequest(1L, "1:7"));
  }

  private static MockHttpServletRequestBuilder confirm(RequestPostProcessor role, String body) {
    return post("/api/rooms/7/confirm-availability")
        .with(role)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private static MockHttpServletRequestBuilder release(RequestPostProcessor role, String body) {
    return post("/api/rooms/7/release")
        .with(role)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }
}
