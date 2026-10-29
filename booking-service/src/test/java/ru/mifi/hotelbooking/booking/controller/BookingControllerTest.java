package ru.mifi.hotelbooking.booking.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import ru.mifi.hotelbooking.booking.client.dto.RecommendQuery;
import ru.mifi.hotelbooking.booking.client.dto.RoomResponse;
import ru.mifi.hotelbooking.booking.dto.BookingResponse;
import ru.mifi.hotelbooking.booking.dto.CreateBookingRequest;
import ru.mifi.hotelbooking.booking.dto.PageResponse;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.exception.BadRequestException;
import ru.mifi.hotelbooking.booking.exception.NotFoundException;
import ru.mifi.hotelbooking.booking.security.AuthenticatedUser;
import ru.mifi.hotelbooking.booking.service.BookingCreation;
import ru.mifi.hotelbooking.booking.service.BookingQueryService;
import ru.mifi.hotelbooking.booking.service.BookingService;
import ru.mifi.hotelbooking.booking.service.RoomRecommendationService;
import ru.mifi.hotelbooking.booking.support.TestJwt;
import ru.mifi.hotelbooking.booking.support.TestSecurityConfig;
import ru.mifi.hotelbooking.booking.support.WebMvcSecurityTestConfig;

@WebMvcTest(BookingController.class)
@Import(WebMvcSecurityTestConfig.class)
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
  @MockitoBean private BookingService bookingService;
  @MockitoBean private RoomRecommendationService roomRecommendationService;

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
  @DisplayName("page и size передаются в сервис, поля страницы — в ответе")
  void getBookings_pageAndSize_passedToService() throws Exception {
    // given
    given(bookingQueryService.findOwn(eq(2L), eq(null), any()))
        .willReturn(new PageResponse<>(List.of(BOOKING_2), 1, 2, 3, 2));
    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);

    // when
    var result =
        mockMvc.perform(
            get("/api/bookings").param("page", "1").param("size", "2").with(TestJwt.user(2)));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page").value(1))
        .andExpect(jsonPath("$.size").value(2))
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.totalPages").value(2));
    verify(bookingQueryService).findOwn(eq(2L), eq(null), pageable.capture());
    assertThat(pageable.getValue().getPageNumber()).isEqualTo(1);
    assertThat(pageable.getValue().getPageSize()).isEqualTo(2);
  }

  @Test
  @DisplayName("size > 100 обрезается до 100, а не отвергается")
  void getBookings_sizeOver100_isCappedTo100() throws Exception {
    // given
    given(bookingQueryService.findOwn(eq(2L), eq(null), any()))
        .willReturn(new PageResponse<>(List.of(), 0, 100, 0, 0));
    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);

    // when
    mockMvc
        .perform(get("/api/bookings").param("size", "500").with(TestJwt.user(2)))
        .andExpect(status().isOk());

    // then
    verify(bookingQueryService).findOwn(eq(2L), eq(null), pageable.capture());
    assertThat(pageable.getValue().getPageSize()).isEqualTo(100);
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
  @DisplayName("POST с нечитаемым JSON — 400 BAD_REQUEST с безопасным текстом, без деталей парсера")
  void createBooking_malformedJson_returns400WithSafeMessage() throws Exception {
    // given
    var request = postBooking("{\"roomId\": ");

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
        .andExpect(jsonPath("$.message").value("Malformed request body"));
    verifyNoInteractions(bookingService);
  }

  @Test
  @DisplayName("GET /bookings/{id} с нечисловым id — 400 BAD_REQUEST с именем параметра")
  void getBooking_nonNumericId_returns400WithParameterName() throws Exception {
    // given
    var request = get("/api/bookings/abc").with(TestJwt.user(2));

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
        .andExpect(jsonPath("$.message").value("Invalid value for parameter id"));
    verifyNoInteractions(bookingQueryService);
  }

  @Test
  @DisplayName("POST: endDate <= startDate — 400 VALIDATION_FAILED с полем endDate")
  void createBooking_endDateNotAfterStartDate_returns400() throws Exception {
    // given
    String body =
        """
        {"requestId":"%s","roomId":1,"startDate":"2026-11-07","endDate":"2026-11-07"}"""
            .formatted(UUID.randomUUID());

    // when
    var result = mockMvc.perform(postBooking(body));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("endDate"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("must be after startDate"));
    verifyNoInteractions(bookingService);
  }

  @Test
  @DisplayName("POST: startDate раньше сегодня (по бину Clock) — 400 с полем startDate")
  void createBooking_startDateInPast_returns400() throws Exception {
    // given: «сегодня» по FixedClockConfig — 2026-10-28
    String body =
        """
        {"requestId":"%s","roomId":1,"startDate":"2026-10-27","endDate":"2026-10-30"}"""
            .formatted(UUID.randomUUID());

    // when
    var result = mockMvc.perform(postBooking(body));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(containsInAnyOrder("startDate")));
    verifyNoInteractions(bookingService);
  }

  @Test
  @DisplayName("POST: заезд сегодня допустим — сервис вызывается")
  void createBooking_startDateToday_accepted() throws Exception {
    // given
    given(bookingService.create(eq(2L), any())).willReturn(new BookingCreation(BOOKING_2, true));
    String body =
        """
        {"requestId":"%s","roomId":1,"startDate":"2026-10-28","endDate":"2026-10-29"}"""
            .formatted(UUID.randomUUID());

    // when
    var result = mockMvc.perform(postBooking(body));

    // then
    result.andExpect(status().isCreated());
  }

  @Test
  @DisplayName("POST: autoSelect=false без roomId — 400 с полем roomId")
  void createBooking_manualWithoutRoomId_returns400() throws Exception {
    // given
    String body =
        """
        {"requestId":"%s","autoSelect":false,"startDate":"2026-11-07","endDate":"2026-11-09"}"""
            .formatted(UUID.randomUUID());

    // when
    var result = mockMvc.perform(postBooking(body));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("roomId"));
    verifyNoInteractions(bookingService);
  }

  @Test
  @DisplayName("POST: нет requestId и дат — 400, по ошибке на каждое поле")
  void createBooking_missingRequiredFields_returns400ForEach() throws Exception {
    // given
    String body = "{\"autoSelect\":true}";

    // when
    var result = mockMvc.perform(postBooking(body));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(
            jsonPath("$.fieldErrors[*].field")
                .value(containsInAnyOrder("requestId", "startDate", "endDate")));
  }

  @Test
  @DisplayName("POST: новая бронь — 201 и Location; в сервис уходит uid из токена")
  void createBooking_created_returns201WithLocation() throws Exception {
    // given
    UUID requestId = UUID.randomUUID();
    given(bookingService.create(eq(2L), any())).willReturn(new BookingCreation(BOOKING_2, true));
    ArgumentCaptor<CreateBookingRequest> request =
        ArgumentCaptor.forClass(CreateBookingRequest.class);
    String body =
        """
        {"requestId":"%s","autoSelect":true,"hotelId":3,"startDate":"2026-11-07",
         "endDate":"2026-11-09"}"""
            .formatted(requestId);

    // when
    var result = mockMvc.perform(postBooking(body));

    // then
    result
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", "http://localhost/api/bookings/2"))
        .andExpect(jsonPath("$.id").value(2));
    verify(bookingService).create(eq(2L), request.capture());
    assertThat(request.getValue())
        .isEqualTo(
            new CreateBookingRequest(
                requestId,
                null,
                true,
                3L,
                LocalDate.parse("2026-11-07"),
                LocalDate.parse("2026-11-09")));
  }

  @Test
  @DisplayName("POST: повтор requestId — 200 без Location")
  void createBooking_repeated_returns200WithoutLocation() throws Exception {
    // given
    given(bookingService.create(eq(2L), any())).willReturn(new BookingCreation(BOOKING_2, false));
    String body =
        """
        {"requestId":"%s","roomId":1,"startDate":"2026-11-07","endDate":"2026-11-09"}"""
            .formatted(UUID.randomUUID());

    // when
    var result = mockMvc.perform(postBooking(body));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(header().doesNotExist("Location"))
        .andExpect(jsonPath("$.id").value(2));
  }

  @Test
  @DisplayName("DELETE: отмена — 200 с бронью; в сервис уходит текущий пользователь")
  void cancelBooking_delegatesWithCurrentUser() throws Exception {
    // given
    given(bookingService.cancel(2L, new AuthenticatedUser(1L, true))).willReturn(BOOKING_2);

    // when
    var result = mockMvc.perform(delete("/api/bookings/2").with(TestJwt.admin(1)));

    // then
    result.andExpect(status().isOk()).andExpect(jsonPath("$.id").value(2));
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

  private static MockHttpServletRequestBuilder postBooking(String body) {
    return post("/api/bookings")
        .with(TestJwt.user(2))
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private static RoomResponse room(Long id, int timesBooked) {
    return new RoomResponse(id, 3L, String.valueOf(id), 2, BigDecimal.TEN, true, timesBooked);
  }
}
