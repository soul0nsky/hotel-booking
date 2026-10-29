package ru.mifi.hotelbooking.hotel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ru.mifi.hotelbooking.hotel.support.Jwts.admin;
import static ru.mifi.hotelbooking.hotel.support.Jwts.user;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import ru.mifi.hotelbooking.hotel.dto.HotelPatchRequest;
import ru.mifi.hotelbooking.hotel.dto.HotelRequest;
import ru.mifi.hotelbooking.hotel.dto.HotelResponse;
import ru.mifi.hotelbooking.hotel.dto.PageResponse;
import ru.mifi.hotelbooking.hotel.exception.BadRequestException;
import ru.mifi.hotelbooking.hotel.exception.ConflictException;
import ru.mifi.hotelbooking.hotel.exception.NotFoundException;
import ru.mifi.hotelbooking.hotel.service.HotelService;
import ru.mifi.hotelbooking.hotel.support.WebMvcSecurityTestConfig;

@WebMvcTest(HotelController.class)
@Import(WebMvcSecurityTestConfig.class)
@ActiveProfiles("test")
class HotelControllerTest {

  private static final HotelResponse HOTEL =
      new HotelResponse(
          1L,
          "Северная звезда",
          "ул. Тверская, 7",
          "Москва",
          Instant.parse("2026-10-01T00:00:00Z"));
  private static final String VALID_BODY =
      """
      {"name":"Северная звезда","address":"ул. Тверская, 7","city":"Москва"}
      """;

  @Autowired private MockMvc mockMvc;

  @MockitoBean private HotelService hotelService;

  @Test
  @DisplayName("ADMIN создаёт отель: 201, Location и тело")
  void create_admin_returns201WithLocation() throws Exception {
    // given
    given(hotelService.create(any())).willReturn(HOTEL);

    // when
    var result =
        mockMvc.perform(
            post("/api/hotels")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_BODY));

    // then
    result
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", "http://localhost/api/hotels/1"))
        .andExpect(jsonPath("$.id").value(1))
        .andExpect(jsonPath("$.city").value("Москва"));
    verify(hotelService).create(new HotelRequest("Северная звезда", "ул. Тверская, 7", "Москва"));
  }

  @Test
  @DisplayName("USER не может создать отель: 403 FORBIDDEN в формате ErrorDto")
  void create_user_returns403() throws Exception {
    // given
    var request =
        post("/api/hotels")
            .with(user())
            .contentType(MediaType.APPLICATION_JSON)
            .content(VALID_BODY);

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.error").value("FORBIDDEN"))
        .andExpect(jsonPath("$.path").value("/api/hotels"))
        .andExpect(jsonPath("$.timestamp").value("2026-11-01T09:00:00Z"))
        .andExpect(jsonPath("$.fieldErrors").doesNotExist());
    verifyNoInteractions(hotelService);
  }

  @Test
  @DisplayName("Пустое имя и слишком длинный город: 400 VALIDATION_FAILED с fieldErrors")
  void create_invalidBody_returns400ValidationFailed() throws Exception {
    // given
    String body =
        """
        {"name":" ","address":"addr","city":"%s"}
        """
            .formatted("x".repeat(101));

    // when
    var result =
        mockMvc.perform(
            post("/api/hotels")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[*].field", hasItem("name")))
        .andExpect(jsonPath("$.fieldErrors[*].field", hasItem("city")));
    verifyNoInteractions(hotelService);
  }

  @Test
  @DisplayName("Сообщение Bean Validation на английском и при Accept-Language: ru")
  void create_russianAcceptLanguage_returnsEnglishMessage() throws Exception {
    // given
    String body =
        """
        {"name":"Отель","address":"addr","city":"%s"}
        """
            .formatted("x".repeat(101));

    // when
    var result =
        mockMvc.perform(
            post("/api/hotels")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.ACCEPT_LANGUAGE, "ru")
                .content(body));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].message").value("size must be between 0 and 100"));
  }

  @Test
  @DisplayName("Битый JSON: 400 BAD_REQUEST без деталей парсера")
  void create_malformedJson_returns400BadRequest() throws Exception {
    // given
    var request =
        post("/api/hotels")
            .with(admin())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":");

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
        .andExpect(jsonPath("$.message").value("Malformed request body"));
  }

  @Test
  @DisplayName("Тело не JSON: 415 UNSUPPORTED_MEDIA_TYPE")
  void create_textPlain_returns415() throws Exception {
    // given
    var request = post("/api/hotels").with(admin()).contentType(MediaType.TEXT_PLAIN).content("x");

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isUnsupportedMediaType())
        .andExpect(jsonPath("$.error").value("UNSUPPORTED_MEDIA_TYPE"));
  }

  @Test
  @DisplayName("Неподдерживаемый метод: 405 METHOD_NOT_ALLOWED")
  void put_returns405() throws Exception {
    // given
    var request =
        put("/api/hotels/1").with(admin()).contentType(MediaType.APPLICATION_JSON).content("{}");

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isMethodNotAllowed())
        .andExpect(jsonPath("$.error").value("METHOD_NOT_ALLOWED"));
  }

  @Test
  @DisplayName("Неизвестный путь: 404 NOT_FOUND в формате ErrorDto")
  void unknownPath_returns404NotFound() throws Exception {
    // when
    var result = mockMvc.perform(get("/api/unknown").with(user()));

    // then
    result
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error").value("NOT_FOUND"))
        .andExpect(jsonPath("$.path").value("/api/unknown"));
  }

  @Test
  @DisplayName("USER получает страницу отелей; по умолчанию size=20, sort=id,asc")
  void findAll_user_returns200WithDefaultPageable() throws Exception {
    // given
    given(hotelService.findAll(eq("Москва"), isNull(), any()))
        .willReturn(new PageResponse<>(List.of(HOTEL), 0, 20, 1, 1));
    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);

    // when
    var result = mockMvc.perform(get("/api/hotels").param("city", "Москва").with(user()));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(1))
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.totalPages").value(1));
    verify(hotelService).findAll(eq("Москва"), isNull(), pageable.capture());
    assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
    assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by("id"));
  }

  @Test
  @DisplayName("size > 100 обрезается до 100, а не отклоняется")
  void findAll_sizeOver100_isCappedTo100() throws Exception {
    // given
    given(hotelService.findAll(any(), any(), any()))
        .willReturn(new PageResponse<>(List.of(), 0, 100, 0, 0));
    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);

    // when
    var result = mockMvc.perform(get("/api/hotels").param("size", "500").with(user()));

    // then
    result.andExpect(status().isOk());
    verify(hotelService).findAll(isNull(), isNull(), pageable.capture());
    assertThat(pageable.getValue().getPageSize()).isEqualTo(100);
  }

  @Test
  @DisplayName("Сортировка по неразрешённому полю: 400 BAD_REQUEST")
  void findAll_unsupportedSort_returns400() throws Exception {
    // given
    given(hotelService.findAll(any(), any(), any()))
        .willThrow(new BadRequestException("Sorting by 'secret' is not supported"));

    // when
    var result = mockMvc.perform(get("/api/hotels").param("sort", "secret").with(user()));

    // then
    result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("BAD_REQUEST"));
  }

  @Test
  @DisplayName("Отель по id: 200")
  void findById_existing_returns200() throws Exception {
    // given
    given(hotelService.findById(1L)).willReturn(HOTEL);

    // when
    var result = mockMvc.perform(get("/api/hotels/1").with(user()));

    // then
    result.andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Северная звезда"));
  }

  @Test
  @DisplayName("Нет отеля: 404 HOTEL_NOT_FOUND")
  void findById_missing_returns404() throws Exception {
    // given
    given(hotelService.findById(99L)).willThrow(NotFoundException.hotel(99L));

    // when
    var result = mockMvc.perform(get("/api/hotels/99").with(user()));

    // then
    result
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error").value("HOTEL_NOT_FOUND"))
        .andExpect(jsonPath("$.message").value("Hotel 99 not found"));
  }

  @Test
  @DisplayName("id не число: 400 BAD_REQUEST")
  void findById_nonNumericId_returns400() throws Exception {
    // when
    var result = mockMvc.perform(get("/api/hotels/abc").with(user()));

    // then
    result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("BAD_REQUEST"));
  }

  @Test
  @DisplayName("ADMIN частично меняет отель: null-поля передаются как «не менять»")
  void update_admin_returns200() throws Exception {
    // given
    given(hotelService.update(eq(1L), any())).willReturn(HOTEL);

    // when
    var result =
        mockMvc.perform(
            patch("/api/hotels/1")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"city\":\"Москва\"}"));

    // then
    result.andExpect(status().isOk());
    verify(hotelService).update(1L, new HotelPatchRequest(null, null, "Москва"));
  }

  @Test
  @DisplayName("PATCH строкой из пробелов: 400 VALIDATION_FAILED")
  void update_whitespaceName_returns400() throws Exception {
    // given
    var request =
        patch("/api/hotels/1")
            .with(admin())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"   \"}");

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("name"));
    verifyNoInteractions(hotelService);
  }

  @Test
  @DisplayName("USER не может менять отель: 403")
  void update_user_returns403() throws Exception {
    // given
    var request =
        patch("/api/hotels/1")
            .with(user())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"x\"}");

    // when
    var result = mockMvc.perform(request);

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("ADMIN удаляет отель без активных броней: 204")
  void delete_admin_returns204() throws Exception {
    // when
    var result = mockMvc.perform(delete("/api/hotels/1").with(admin()));

    // then
    result.andExpect(status().isNoContent());
    verify(hotelService).delete(1L);
  }

  @Test
  @DisplayName("Удаление отеля с активными бронями: 409 HOTEL_HAS_ACTIVE_RESERVATIONS")
  void delete_withActiveReservations_returns409() throws Exception {
    // given
    willThrow(ConflictException.hotelHasActiveReservations(1L)).given(hotelService).delete(1L);

    // when
    var result = mockMvc.perform(delete("/api/hotels/1").with(admin()));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("HOTEL_HAS_ACTIVE_RESERVATIONS"));
  }

  @Test
  @DisplayName("USER не может удалить отель: 403")
  void delete_user_returns403() throws Exception {
    // when
    var result = mockMvc.perform(delete("/api/hotels/1").with(user()));

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    verifyNoInteractions(hotelService);
  }

  @Test
  @DisplayName("Непредвиденная ошибка: 500 INTERNAL_ERROR без деталей")
  void findById_unexpectedError_returns500() throws Exception {
    // given
    given(hotelService.findById(1L)).willThrow(new IllegalStateException("db password is 42"));

    // when
    var result = mockMvc.perform(get("/api/hotels/1").with(user()));

    // then
    result
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.message").value("Unexpected error"));
  }
}
