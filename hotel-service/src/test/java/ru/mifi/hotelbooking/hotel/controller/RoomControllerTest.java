package ru.mifi.hotelbooking.hotel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItems;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ru.mifi.hotelbooking.hotel.support.Jwts.admin;
import static ru.mifi.hotelbooking.hotel.support.Jwts.service;
import static ru.mifi.hotelbooking.hotel.support.Jwts.user;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import ru.mifi.hotelbooking.hotel.dto.PageResponse;
import ru.mifi.hotelbooking.hotel.dto.RoomPatchRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomResponse;
import ru.mifi.hotelbooking.hotel.dto.RoomSearchCriteria;
import ru.mifi.hotelbooking.hotel.exception.BadRequestException;
import ru.mifi.hotelbooking.hotel.exception.ConflictException;
import ru.mifi.hotelbooking.hotel.exception.NotFoundException;
import ru.mifi.hotelbooking.hotel.service.RoomService;
import ru.mifi.hotelbooking.hotel.support.WebMvcSecurityTestConfig;

@WebMvcTest(RoomController.class)
@Import(WebMvcSecurityTestConfig.class)
@ActiveProfiles("test")
class RoomControllerTest {

  private static final RoomResponse ROOM =
      new RoomResponse(1L, 1L, "101", 2, new BigDecimal("4500.00"), true, 2);
  private static final String VALID_BODY =
      """
      {"hotelId":1,"number":"101","capacity":2,"pricePerNight":4500.00}
      """;

  @Autowired private MockMvc mockMvc;

  @MockitoBean private RoomService roomService;

  @Test
  @DisplayName("ADMIN создаёт номер: 201 и Location; available не передан — уходит null")
  void create_admin_returns201WithLocation() throws Exception {
    // given
    given(roomService.create(any())).willReturn(ROOM);

    // when
    var result =
        mockMvc.perform(
            post("/api/rooms")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_BODY));

    // then
    result
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", "http://localhost/api/rooms/1"))
        .andExpect(jsonPath("$.hotelId").value(1))
        .andExpect(jsonPath("$.timesBooked").value(2));
    verify(roomService).create(new RoomRequest(1L, "101", 2, new BigDecimal("4500.00"), null));
  }

  @Test
  @DisplayName("USER не может создать номер: 403 FORBIDDEN")
  void create_user_returns403() throws Exception {
    // given
    var request =
        post("/api/rooms").with(user()).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY);

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error").value("FORBIDDEN"))
        .andExpect(jsonPath("$.status").value(403));
    verifyNoInteractions(roomService);
  }

  @Test
  @DisplayName(
      "Вместимость 11, цена 0 и три знака после запятой, нет hotelId: 400 VALIDATION_FAILED")
  void create_invalidBody_returns400ValidationFailed() throws Exception {
    // given
    String body =
        """
        {"number":"101","capacity":11,"pricePerNight":0.001}
        """;

    // when
    var result =
        mockMvc.perform(
            post("/api/rooms").with(admin()).contentType(MediaType.APPLICATION_JSON).content(body));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(
            jsonPath("$.fieldErrors[*].field", hasItems("hotelId", "capacity", "pricePerNight")));
    verifyNoInteractions(roomService);
  }

  @Test
  @DisplayName("Номер в несуществующем отеле: 404 HOTEL_NOT_FOUND")
  void create_missingHotel_returns404() throws Exception {
    // given
    given(roomService.create(any())).willThrow(NotFoundException.hotel(1L));

    // when
    var result =
        mockMvc.perform(
            post("/api/rooms")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_BODY));

    // then
    result.andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("HOTEL_NOT_FOUND"));
  }

  @Test
  @DisplayName("Номер уже есть в отеле: 409 ROOM_NUMBER_TAKEN")
  void create_numberTaken_returns409() throws Exception {
    // given
    given(roomService.create(any())).willThrow(ConflictException.roomNumberTaken(1L, "101"));

    // when
    var result =
        mockMvc.perform(
            post("/api/rooms")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_BODY));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("ROOM_NUMBER_TAKEN"));
  }

  @Test
  @DisplayName("USER ищет свободные номера: даты и фильтры уходят в сервис, available=true")
  void findAll_userWithDates_returns200() throws Exception {
    // given
    given(roomService.findAll(any(), any()))
        .willReturn(new PageResponse<>(List.of(ROOM), 0, 20, 1, 1));
    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);

    // when
    var result =
        mockMvc.perform(
            get("/api/rooms")
                .param("hotelId", "1")
                .param("minCapacity", "2")
                .param("startDate", "2026-11-10")
                .param("endDate", "2026-11-12")
                .with(user()));

    // then
    result.andExpect(status().isOk()).andExpect(jsonPath("$.content[0].number").value("101"));
    verify(roomService)
        .findAll(
            eq(
                new RoomSearchCriteria(
                    1L, 2, true, LocalDate.parse("2026-11-10"), LocalDate.parse("2026-11-12"))),
            pageable.capture());
    assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by("id"));
    assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
  }

  @Test
  @DisplayName("USER запрашивает выведенные из эксплуатации номера: 403")
  void findAll_userAvailableFalse_returns403() throws Exception {
    // when
    var result = mockMvc.perform(get("/api/rooms").param("available", "false").with(user()));

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    verifyNoInteractions(roomService);
  }

  @Test
  @DisplayName("ADMIN видит выведенные из эксплуатации номера: 200")
  void findAll_adminAvailableFalse_returns200() throws Exception {
    // given
    given(roomService.findAll(any(), any())).willReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));

    // when
    var result = mockMvc.perform(get("/api/rooms").param("available", "false").with(admin()));

    // then
    result.andExpect(status().isOk());
    verify(roomService).findAll(eq(new RoomSearchCriteria(null, null, false, null, null)), any());
  }

  @Test
  @DisplayName("SERVICE на пользовательский список и карточку номера: 403")
  void findAllAndFindById_service_returns403() throws Exception {
    // when
    var list = mockMvc.perform(get("/api/rooms").with(service()));
    var one = mockMvc.perform(get("/api/rooms/1").with(service()));

    // then
    list.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    one.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    verifyNoInteractions(roomService);
  }

  @Test
  @DisplayName("Дата не в ISO-формате: 400 BAD_REQUEST")
  void findAll_malformedDate_returns400() throws Exception {
    // when
    var result =
        mockMvc.perform(
            get("/api/rooms")
                .param("startDate", "10.11.2026")
                .param("endDate", "2026-11-12")
                .with(user()));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
        .andExpect(jsonPath("$.message").value("Invalid value for parameter startDate"));
  }

  @Test
  @DisplayName("Ошибка дат из сервиса (endDate <= startDate): 400 BAD_REQUEST")
  void findAll_invalidDateRange_returns400() throws Exception {
    // given
    given(roomService.findAll(any(), any()))
        .willThrow(new BadRequestException("endDate must be after startDate"));

    // when
    var result =
        mockMvc.perform(
            get("/api/rooms")
                .param("startDate", "2026-11-12")
                .param("endDate", "2026-11-12")
                .with(user()));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
        .andExpect(jsonPath("$.message").value("endDate must be after startDate"));
  }

  @Test
  @DisplayName("SERVICE получает рекомендации; limit по умолчанию 10")
  void recommend_service_returns200List() throws Exception {
    // given
    given(roomService.recommend(any(), anyInt())).willReturn(List.of(ROOM));

    // when
    var result =
        mockMvc.perform(
            get("/api/rooms/recommend")
                .param("hotelId", "1")
                .param("startDate", "2026-11-10")
                .param("endDate", "2026-11-12")
                .with(service()));

    // then
    result.andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(1));
    verify(roomService)
        .recommend(
            new RoomSearchCriteria(
                1L, null, true, LocalDate.parse("2026-11-10"), LocalDate.parse("2026-11-12")),
            10);
  }

  @Test
  @DisplayName("USER получает рекомендации: 200")
  void recommend_user_returns200() throws Exception {
    // given
    given(roomService.recommend(any(), anyInt())).willReturn(List.of());

    // when
    var result =
        mockMvc.perform(
            get("/api/rooms/recommend")
                .param("startDate", "2026-11-10")
                .param("endDate", "2026-11-12")
                .param("limit", "50")
                .with(user()));

    // then
    result.andExpect(status().isOk()).andExpect(jsonPath("$").isArray());
    verify(roomService).recommend(any(), eq(50));
  }

  @Test
  @DisplayName("Рекомендации без роли USER/ADMIN/SERVICE: 403")
  void recommend_unknownRole_returns403() throws Exception {
    // given
    var guest = jwt().authorities(new SimpleGrantedAuthority("ROLE_GUEST"));

    // when
    var result =
        mockMvc.perform(
            get("/api/rooms/recommend")
                .param("startDate", "2026-11-10")
                .param("endDate", "2026-11-12")
                .with(guest));

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("Рекомендации без startDate: 400 BAD_REQUEST")
  void recommend_missingStartDate_returns400() throws Exception {
    // when
    var result =
        mockMvc.perform(get("/api/rooms/recommend").param("endDate", "2026-11-12").with(user()));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
        .andExpect(jsonPath("$.message").value("Required parameter startDate is missing"));
    verifyNoInteractions(roomService);
  }

  @Test
  @DisplayName("limit = 51: 400 VALIDATION_FAILED с полем limit")
  void recommend_limitOutOfRange_returns400() throws Exception {
    // when
    var result =
        mockMvc.perform(
            get("/api/rooms/recommend")
                .param("startDate", "2026-11-10")
                .param("endDate", "2026-11-12")
                .param("limit", "51")
                .with(user()));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("limit"));
    verifyNoInteractions(roomService);
  }

  @Test
  @DisplayName("Номер по id: 200; нет номера: 404 ROOM_NOT_FOUND")
  void findById_missing_returns404() throws Exception {
    // given
    given(roomService.findById(1L)).willReturn(ROOM);
    given(roomService.findById(99L)).willThrow(NotFoundException.room(99L));

    // when
    var found = mockMvc.perform(get("/api/rooms/1").with(user()));
    var missing = mockMvc.perform(get("/api/rooms/99").with(user()));

    // then
    found.andExpect(status().isOk()).andExpect(jsonPath("$.number").value("101"));
    missing.andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("ROOM_NOT_FOUND"));
  }

  @Test
  @DisplayName("ADMIN меняет номер частично: 200")
  void update_admin_returns200() throws Exception {
    // given
    given(roomService.update(eq(1L), any())).willReturn(ROOM);

    // when
    var result =
        mockMvc.perform(
            patch("/api/rooms/1")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"available\":false}"));

    // then
    result.andExpect(status().isOk());
    verify(roomService).update(1L, new RoomPatchRequest(null, null, null, false));
  }

  @Test
  @DisplayName("PATCH номера строкой из пробелов и capacity 0: 400 VALIDATION_FAILED")
  void update_invalidPatch_returns400() throws Exception {
    // given
    var request =
        patch("/api/rooms/1")
            .with(admin())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"number\":\"  \",\"capacity\":0}");

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[*].field", hasItems("number", "capacity")));
    verifyNoInteractions(roomService);
  }

  @Test
  @DisplayName("PATCH на занятый номер: 409 ROOM_NUMBER_TAKEN")
  void update_numberTaken_returns409() throws Exception {
    // given
    given(roomService.update(eq(1L), any()))
        .willThrow(ConflictException.roomNumberTaken(1L, "102"));

    // when
    var result =
        mockMvc.perform(
            patch("/api/rooms/1")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"number\":\"102\"}"));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("ROOM_NUMBER_TAKEN"));
  }

  @Test
  @DisplayName("USER не может менять номер: 403")
  void update_user_returns403() throws Exception {
    // given
    var request =
        patch("/api/rooms/1")
            .with(user())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"available\":false}");

    // when
    var result = mockMvc.perform(request);

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("ADMIN удаляет свободный номер: 204")
  void delete_admin_returns204() throws Exception {
    // when
    var result = mockMvc.perform(delete("/api/rooms/12").with(admin()));

    // then
    result.andExpect(status().isNoContent());
    verify(roomService).delete(12L);
  }

  @Test
  @DisplayName("Удаление номера с активной бронью: 409 ROOM_HAS_ACTIVE_RESERVATIONS")
  void delete_busyRoom_returns409() throws Exception {
    // given
    willThrow(ConflictException.roomHasActiveReservations(1L)).given(roomService).delete(1L);

    // when
    var result = mockMvc.perform(delete("/api/rooms/1").with(admin()));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("ROOM_HAS_ACTIVE_RESERVATIONS"));
  }

  @Test
  @DisplayName("USER не может удалить номер: 403")
  void delete_user_returns403() throws Exception {
    // when
    var result = mockMvc.perform(delete("/api/rooms/1").with(user()));

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    verifyNoInteractions(roomService);
  }
}
