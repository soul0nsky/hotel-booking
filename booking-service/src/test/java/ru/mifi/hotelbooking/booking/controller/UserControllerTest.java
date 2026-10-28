package ru.mifi.hotelbooking.booking.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import ru.mifi.hotelbooking.booking.dto.CreateUserRequest;
import ru.mifi.hotelbooking.booking.dto.PageResponse;
import ru.mifi.hotelbooking.booking.dto.UpdateUserRequest;
import ru.mifi.hotelbooking.booking.dto.UserResponse;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.exception.ConflictException;
import ru.mifi.hotelbooking.booking.exception.NotFoundException;
import ru.mifi.hotelbooking.booking.repository.UserRepository;
import ru.mifi.hotelbooking.booking.service.UserService;
import ru.mifi.hotelbooking.booking.support.TestJwt;
import ru.mifi.hotelbooking.booking.support.TestSecurityConfig;

@WebMvcTest(UserController.class)
@Import(TestSecurityConfig.class)
@ActiveProfiles("test")
class UserControllerTest {

  private static final UserResponse USER_2 =
      new UserResponse(2L, "user1", Role.USER, Instant.parse("2026-10-01T10:00:00Z"));
  private static final String VALID_CREATE =
      """
      {"username":"new_user","password":"secret123","role":"USER"}""";

  @Autowired private MockMvc mockMvc;

  @MockitoBean private UserService userService;

  /** Зависимость резолвера текущего пользователя, который @WebMvcTest поднимает всегда. */
  @MockitoBean private UserRepository userRepository;

  @Test
  @DisplayName("ADMIN получает страницу пользователей в PageResponse")
  void getUsers_admin_returns200Page() throws Exception {
    // given
    given(userService.findAll(any())).willReturn(new PageResponse<>(List.of(USER_2), 0, 20, 1, 1));

    // when
    var result = mockMvc.perform(get("/api/users").with(TestJwt.admin(1)));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].username").value("user1"))
        .andExpect(jsonPath("$.content[0].password").doesNotExist())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.totalPages").value(1));
  }

  @Test
  @DisplayName("USER на ADMIN-методе получает 403 с телом ErrorDto, сервис не вызывается")
  void getUsers_user_returns403ErrorDto() throws Exception {
    // given
    var request = get("/api/users").with(TestJwt.user(2));

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.error").value("FORBIDDEN"))
        .andExpect(jsonPath("$.path").value("/api/users"))
        .andExpect(jsonPath("$.timestamp").value(TestSecurityConfig.NOW.toString()))
        .andExpect(jsonPath("$.fieldErrors").doesNotExist());
    verifyNoInteractions(userService);
  }

  @Test
  @DisplayName("Без параметров — сортировка id,asc и размер 20")
  void getUsers_noParams_defaultsToIdAsc() throws Exception {
    // given
    given(userService.findAll(any())).willReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));
    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);

    // when
    mockMvc.perform(get("/api/users").with(TestJwt.admin(1))).andExpect(status().isOk());

    // then
    verify(userService).findAll(pageable.capture());
    assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
    assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by(Sort.Direction.ASC, "id"));
  }

  @Test
  @DisplayName("size > 100 обрезается до 100, а не отвергается")
  void getUsers_sizeOver100_isCappedTo100() throws Exception {
    // given
    given(userService.findAll(any())).willReturn(new PageResponse<>(List.of(), 0, 100, 0, 0));
    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);

    // when
    mockMvc
        .perform(get("/api/users").param("size", "500").with(TestJwt.admin(1)))
        .andExpect(status().isOk());

    // then
    verify(userService).findAll(pageable.capture());
    assertThat(pageable.getValue().getPageSize()).isEqualTo(100);
  }

  @Test
  @DisplayName("ADMIN получает пользователя по id без пароля")
  void getUser_exists_returns200() throws Exception {
    // given
    given(userService.findById(2L)).willReturn(USER_2);

    // when
    var result = mockMvc.perform(get("/api/users/2").with(TestJwt.admin(1)));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(2))
        .andExpect(jsonPath("$.role").value("USER"))
        .andExpect(jsonPath("$.password").doesNotExist());
  }

  @Test
  @DisplayName("Несуществующий пользователь — 404 USER_NOT_FOUND")
  void getUser_missing_returns404() throws Exception {
    // given
    given(userService.findById(42L)).willThrow(NotFoundException.user(42L));

    // when
    var result = mockMvc.perform(get("/api/users/42").with(TestJwt.admin(1)));

    // then
    result
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error").value("USER_NOT_FOUND"))
        .andExpect(jsonPath("$.message").value("User 42 not found"));
  }

  @Test
  @DisplayName("Нечисловой id — 400 BAD_REQUEST")
  void getUser_nonNumericId_returns400() throws Exception {
    // given
    var request = get("/api/users/abc").with(TestJwt.admin(1));

    // when
    var result = mockMvc.perform(request);

    // then
    result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("BAD_REQUEST"));
  }

  @Test
  @DisplayName("USER не может смотреть пользователя по id — 403")
  void getUser_user_returns403() throws Exception {
    // given
    var request = get("/api/users/2").with(TestJwt.user(2));

    // when
    var result = mockMvc.perform(request);

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("Создание пользователя — 201, Location и тело без пароля")
  void createUser_valid_returns201WithLocation() throws Exception {
    // given
    given(userService.create(new CreateUserRequest("new_user", "secret123", Role.USER)))
        .willReturn(new UserResponse(100L, "new_user", Role.USER, TestSecurityConfig.NOW));

    // when
    var result =
        mockMvc.perform(
            post("/api/users")
                .with(TestJwt.admin(1))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_CREATE));

    // then
    result
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", "http://localhost/api/users/100"))
        .andExpect(jsonPath("$.id").value(100))
        .andExpect(jsonPath("$.password").doesNotExist());
  }

  @Test
  @DisplayName("USER не может создавать пользователей — 403")
  void createUser_user_returns403() throws Exception {
    // given
    var request =
        post("/api/users")
            .with(TestJwt.user(2))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content(VALID_CREATE);

    // when
    var result = mockMvc.perform(request);

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    verifyNoInteractions(userService);
  }

  @Test
  @DisplayName("Пустые поля — 400 VALIDATION_FAILED со списком полей")
  void createUser_blankFields_returns400WithFieldErrors() throws Exception {
    // given
    var request =
        post("/api/users")
            .with(TestJwt.admin(1))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"username":"","password":"","role":null}""");

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[?(@.field == 'username')]").exists())
        .andExpect(jsonPath("$.fieldErrors[?(@.field == 'password')]").exists())
        .andExpect(jsonPath("$.fieldErrors[?(@.field == 'role')]").exists());
    verifyNoInteractions(userService);
  }

  @Test
  @DisplayName("Логин с недопустимыми символами — 400 VALIDATION_FAILED")
  void createUser_usernameWithSpaces_returns400() throws Exception {
    // given
    var request =
        post("/api/users")
            .with(TestJwt.admin(1))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"username":"bad name","password":"secret123","role":"USER"}""");

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("username"));
  }

  @Test
  @DisplayName("Пароль из 40 кириллических символов (80 байт > 72) — 400, а не 500 от BCrypt")
  void createUser_passwordOver72Bytes_returns400() throws Exception {
    // given
    String password = "п".repeat(40);
    var request =
        post("/api/users")
            .with(TestJwt.admin(1))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"username\":\"new_user\",\"password\":\"" + password + "\",\"role\":\"USER\"}");

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("password"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("must not exceed 72 bytes in UTF-8"));
    verifyNoInteractions(userService);
  }

  @Test
  @DisplayName("Неизвестная роль в JSON — 400 BAD_REQUEST")
  void createUser_unknownRole_returns400() throws Exception {
    // given
    var request =
        post("/api/users")
            .with(TestJwt.admin(1))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"username":"new_user","password":"secret123","role":"ROOT"}""");

    // when
    var result = mockMvc.perform(request);

    // then
    result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("BAD_REQUEST"));
  }

  @Test
  @DisplayName("Битый JSON — 400 BAD_REQUEST")
  void createUser_malformedJson_returns400() throws Exception {
    // given
    var request =
        post("/api/users")
            .with(TestJwt.admin(1))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":");

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
        .andExpect(jsonPath("$.path").value("/api/users"));
  }

  @Test
  @DisplayName("Тело не application/json — 415 UNSUPPORTED_MEDIA_TYPE")
  void createUser_textPlain_returns415() throws Exception {
    // given
    var request =
        post("/api/users")
            .with(TestJwt.admin(1))
            .with(csrf())
            .contentType(MediaType.TEXT_PLAIN)
            .content("hello");

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isUnsupportedMediaType())
        .andExpect(jsonPath("$.error").value("UNSUPPORTED_MEDIA_TYPE"));
  }

  @Test
  @DisplayName("Занятый логин при создании — 409 USERNAME_TAKEN")
  void createUser_usernameTaken_returns409() throws Exception {
    // given
    given(userService.create(any())).willThrow(ConflictException.usernameTaken("new_user"));

    // when
    var result =
        mockMvc.perform(
            post("/api/users")
                .with(TestJwt.admin(1))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_CREATE));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.status").value(409))
        .andExpect(jsonPath("$.error").value("USERNAME_TAKEN"));
  }

  @Test
  @DisplayName("Неподдерживаемый метод — 405 METHOD_NOT_ALLOWED")
  void putUser_methodNotSupported_returns405() throws Exception {
    // given
    var request =
        put("/api/users/2")
            .with(TestJwt.admin(1))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{}");

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isMethodNotAllowed())
        .andExpect(jsonPath("$.error").value("METHOD_NOT_ALLOWED"));
  }

  @Test
  @DisplayName("PATCH с частью полей — 200, отсутствующие поля приходят как null")
  void updateUser_partial_returns200() throws Exception {
    // given
    given(userService.update(2L, new UpdateUserRequest(null, null, Role.ADMIN)))
        .willReturn(new UserResponse(2L, "user1", Role.ADMIN, USER_2.createdAt()));

    // when
    var result =
        mockMvc.perform(
            patch("/api/users/2")
                .with(TestJwt.admin(1))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"ADMIN\"}"));

    // then
    result.andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
  }

  @Test
  @DisplayName("PATCH с паролем из одних пробелов — 400 VALIDATION_FAILED")
  void updateUser_blankPassword_returns400() throws Exception {
    // given
    var request =
        patch("/api/users/2")
            .with(TestJwt.admin(1))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"password\":\"          \"}");

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("password"));
    verifyNoInteractions(userService);
  }

  @Test
  @DisplayName("PATCH с паролем > 72 байт — 400 VALIDATION_FAILED")
  void updateUser_passwordOver72Bytes_returns400() throws Exception {
    // given
    var request =
        patch("/api/users/2")
            .with(TestJwt.admin(1))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"password\":\"" + "ж".repeat(37) + "\"}");

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("password"));
  }

  @Test
  @DisplayName("PATCH на занятый логин — 409 USERNAME_TAKEN")
  void updateUser_usernameTaken_returns409() throws Exception {
    // given
    given(userService.update(eq(2L), any())).willThrow(ConflictException.usernameTaken("user2"));

    // when
    var result =
        mockMvc.perform(
            patch("/api/users/2")
                .with(TestJwt.admin(1))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"user2\"}"));

    // then
    result.andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("USERNAME_TAKEN"));
  }

  @Test
  @DisplayName("PATCH несуществующего пользователя — 404 USER_NOT_FOUND")
  void updateUser_missing_returns404() throws Exception {
    // given
    given(userService.update(eq(42L), any())).willThrow(NotFoundException.user(42L));

    // when
    var result =
        mockMvc.perform(
            patch("/api/users/42")
                .with(TestJwt.admin(1))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"USER\"}"));

    // then
    result.andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("USER_NOT_FOUND"));
  }

  @Test
  @DisplayName("USER не может менять пользователей — 403")
  void updateUser_user_returns403() throws Exception {
    // given
    var request =
        patch("/api/users/2")
            .with(TestJwt.user(2))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"role\":\"ADMIN\"}");

    // when
    var result = mockMvc.perform(request);

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    verifyNoInteractions(userService);
  }

  @Test
  @DisplayName("Удаление пользователя без броней — 204")
  void deleteUser_withoutBookings_returns204() throws Exception {
    // given
    var request = delete("/api/users/2").with(TestJwt.admin(1)).with(csrf());

    // when
    var result = mockMvc.perform(request);

    // then
    result.andExpect(status().isNoContent());
    verify(userService).delete(2L);
  }

  @Test
  @DisplayName("Удаление пользователя с бронями — 409 USER_HAS_BOOKINGS")
  void deleteUser_withBookings_returns409() throws Exception {
    // given
    willThrow(ConflictException.userHasBookings(2L)).given(userService).delete(2L);

    // when
    var result = mockMvc.perform(delete("/api/users/2").with(TestJwt.admin(1)).with(csrf()));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("USER_HAS_BOOKINGS"));
  }

  @Test
  @DisplayName("Удаление несуществующего пользователя — 404 USER_NOT_FOUND")
  void deleteUser_missing_returns404() throws Exception {
    // given
    willThrow(NotFoundException.user(42L)).given(userService).delete(42L);

    // when
    var result = mockMvc.perform(delete("/api/users/42").with(TestJwt.admin(1)).with(csrf()));

    // then
    result.andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("USER_NOT_FOUND"));
  }

  @Test
  @DisplayName("USER не может удалять пользователей — 403")
  void deleteUser_user_returns403() throws Exception {
    // given
    var request = delete("/api/users/2").with(TestJwt.user(2)).with(csrf());

    // when
    var result = mockMvc.perform(request);

    // then
    result.andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    verifyNoInteractions(userService);
  }
}
