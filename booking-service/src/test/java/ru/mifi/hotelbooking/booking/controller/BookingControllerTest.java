package ru.mifi.hotelbooking.booking.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import ru.mifi.hotelbooking.booking.client.dto.RecommendQuery;
import ru.mifi.hotelbooking.booking.client.dto.RoomResponse;
import ru.mifi.hotelbooking.booking.dto.BookingResponse;
import ru.mifi.hotelbooking.booking.dto.PageResponse;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.exception.BadRequestException;
import ru.mifi.hotelbooking.booking.exception.NotFoundException;
import ru.mifi.hotelbooking.booking.repository.UserRepository;
import ru.mifi.hotelbooking.booking.security.AuthenticatedUser;
import ru.mifi.hotelbooking.booking.service.BookingQueryService;
import ru.mifi.hotelbooking.booking.service.RoomRecommendationService;
import ru.mifi.hotelbooking.booking.support.TestJwt;
import ru.mifi.hotelbooking.booking.support.TestSecurityConfig;

@WebMvcTest(BookingController.class)
@Import(TestSecurityConfig.class)
@ActiveProfiles("test")
class BookingControllerTest {

  private static final BookingResponse BOOKING_2 =
      new BookingResponse(
          2L,
          2L,
          1L,
          LocalDate.parse("2026-11-07"),
          LocalDate.parse("2026-11-10"),
          BookingStatus.CONFIRMED,
          UUID.fromString("00000000-0000-0000-0000-000000000002"),
          TestSecurityConfig.NOW,
          TestSecurityConfig.NOW);

  @Autowired private MockMvc mockMvc;

  @MockitoBean private BookingQueryService bookingQueryService;
  @MockitoBean private RoomRecommendationService roomRecommendationService;

  /** Резолвер текущего пользователя проверяет, что пользователь из uid ещё существует. */
  @MockitoBean private UserRepository userRepository;

  @BeforeEach
  void userFromTokenExists() {
    given(userRepository.existsById(anyLong())).willReturn(true);
  }

  @Test
  @DisplayName("Список броней строится по uid из токена, сортировка по умолчанию createdAt,desc")
  void getBookings_user_usesUidFromTokenAndDefaultSort() throws Exception {
    // given
    given(bookingQueryService.findOwn(eq(2L), eq(null), any()))
        .willReturn(new PageResponse<>(List.of(BOOKING_2), 0, 20, 1, 1));
    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);

    // when
    var result = mockMvc.perform(get("/api/bookings").with(TestJwt.user(2)));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(2))
        .andExpect(jsonPath("$.content[0].startDate").value("2026-11-07"))
        .andExpect(jsonPath("$.content[0].status").value("CONFIRMED"));
    verify(bookingQueryService).findOwn(eq(2L), eq(null), pageable.capture());
    assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "createdAt"));
  }

  @Test
  @DisplayName("ADMIN в списке тоже видит только свои брони — по своему uid")
  void getBookings_admin_usesOwnUid() throws Exception {
    // given
    given(bookingQueryService.findOwn(eq(1L), eq(null), any()))
        .willReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));

    // when
    var result = mockMvc.perform(get("/api/bookings").with(TestJwt.admin(1)));

    // then
    result.andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    verify(bookingQueryService).findOwn(eq(1L), eq(null), any());
  }

  @Test
  @DisplayName("Фильтр status и сортировка передаются в сервис")
  void getBookings_statusAndSort_passedToService() throws Exception {
    // given
    given(bookingQueryService.findOwn(eq(2L), eq(BookingStatus.CANCELLED), any()))
        .willReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));
    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);

    // when
    mockMvc
        .perform(
            get("/api/bookings")
                .param("status", "CANCELLED")
                .param("sort", "startDate,asc")
                .with(TestJwt.user(2)))
        .andExpect(status().isOk());

    // then
    verify(bookingQueryService).findOwn(eq(2L), eq(BookingStatus.CANCELLED), pageable.capture());
    assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by(Sort.Direction.ASC, "startDate"));
  }

  @Test
  @DisplayName("Неизвестный status — 400 BAD_REQUEST")
  void getBookings_unknownStatus_returns400() throws Exception {
    // given
    var request = get("/api/bookings").param("status", "LOST").with(TestJwt.user(2));

    // when
    var result = mockMvc.perform(request);

    // then
    result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    verifyNoInteractions(bookingQueryService);
  }

  @Test
  @DisplayName("Сортировка вне белого списка — 400 BAD_REQUEST")
  void getBookings_sortNotAllowed_returns400() throws Exception {
    // given
    given(bookingQueryService.findOwn(eq(2L), eq(null), any()))
        .willThrow(new BadRequestException("Sorting by 'roomId' is not supported"));

    // when
    var result =
        mockMvc.perform(get("/api/bookings").param("sort", "roomId").with(TestJwt.user(2)));

    // then
    result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("BAD_REQUEST"));
  }

  @Test
  @DisplayName("Сервисный токен (роль SERVICE) не читает брони — 403")
  void getBookings_serviceRole_returns403() throws Exception {
    // given
    var request =
        get("/api/bookings")
            .with(
                SecurityMockMvcRequestPostProcessors.jwt()
                    .jwt(j -> j.subject("booking-service"))
                    .authorities(new SimpleGrantedAuthority("ROLE_SERVICE")));

    // when
    var result = mockMvc.perform(request);

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("Своя бронь по id — 200; в сервис уходит текущий пользователь")
  void getBooking_own_returns200() throws Exception {
    // given
    given(bookingQueryService.findById(2L, new AuthenticatedUser(2L, false))).willReturn(BOOKING_2);

    // when
    var result = mockMvc.perform(get("/api/bookings/2").with(TestJwt.user(2)));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(2))
        .andExpect(jsonPath("$.requestId").value("00000000-0000-0000-0000-000000000002"));
  }

  @Test
  @DisplayName("ADMIN запрашивает бронь как администратор")
  void getBooking_admin_passesAdminFlag() throws Exception {
    // given
    given(bookingQueryService.findById(2L, new AuthenticatedUser(1L, true))).willReturn(BOOKING_2);

    // when
    var result = mockMvc.perform(get("/api/bookings/2").with(TestJwt.admin(1)));

    // then
    result.andExpect(status().isOk()).andExpect(jsonPath("$.userId").value(2));
  }

  @Test
  @DisplayName("Чужая или несуществующая бронь — 404 BOOKING_NOT_FOUND")
  void getBooking_foreign_returns404() throws Exception {
    // given
    given(bookingQueryService.findById(1L, new AuthenticatedUser(3L, false)))
        .willThrow(NotFoundException.booking(1L));

    // when
    var result = mockMvc.perform(get("/api/bookings/1").with(TestJwt.user(3)));

    // then
    result
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.error").value("BOOKING_NOT_FOUND"))
        .andExpect(jsonPath("$.path").value("/api/bookings/1"));
  }

  @Test
  @DisplayName("Непредвиденная ошибка — 500 INTERNAL_ERROR без деталей")
  void getBooking_unexpectedError_returns500WithoutDetails() throws Exception {
    // given
    given(bookingQueryService.findById(any(), any()))
        .willThrow(new IllegalStateException("db password is hunter2"));

    // when
    var result = mockMvc.perform(get("/api/bookings/2").with(TestJwt.user(2)));

    // then
    result
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.message").value("Unexpected error"));
  }

  @Test
  @DisplayName("Неизвестный путь — 404 NOT_FOUND в формате ErrorDto")
  void unknownPath_returns404NotFound() throws Exception {
    // given
    var request = get("/api/nothing-here").with(TestJwt.user(2));

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error").value("NOT_FOUND"))
        .andExpect(jsonPath("$.path").value("/api/nothing-here"));
  }

  @Test
  @DisplayName("GET /recommendations: параметры уходят в сервис, порядок ответа сохраняется")
  void getRecommendations_passesParametersAndKeepsOrder() throws Exception {
    // given
    RecommendQuery query =
        new RecommendQuery(LocalDate.parse("2026-11-07"), LocalDate.parse("2026-11-09"), 3L, 2, 5);
    given(roomRecommendationService.recommend(query)).willReturn(List.of(room(9L, 0), room(4L, 3)));

    // when
    var result =
        mockMvc.perform(
            get("/api/bookings/recommendations")
                .param("startDate", "2026-11-07")
                .param("endDate", "2026-11-09")
                .param("hotelId", "3")
                .param("minCapacity", "2")
                .param("limit", "5")
                .with(TestJwt.user(2)));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value(9))
        .andExpect(jsonPath("$[1].id").value(4));
  }

  @Test
  @DisplayName("GET /recommendations без endDate — 400 BAD_REQUEST, Hotel не вызывается")
  void getRecommendations_missingEndDate_returns400() throws Exception {
    // given
    var request =
        get("/api/bookings/recommendations").param("startDate", "2026-11-07").with(TestJwt.user(2));

    // when
    var result = mockMvc.perform(request);

    // then
    result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    verifyNoInteractions(roomRecommendationService);
  }

  private static RoomResponse room(Long id, int timesBooked) {
    return new RoomResponse(id, 3L, String.valueOf(id), 2, BigDecimal.TEN, true, timesBooked);
  }
}
