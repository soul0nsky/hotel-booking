package ru.mifi.hotelbooking.booking.controller;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import ru.mifi.hotelbooking.booking.config.SecurityConfig;
import ru.mifi.hotelbooking.booking.dto.AuthResponse;
import ru.mifi.hotelbooking.booking.dto.LoginRequest;
import ru.mifi.hotelbooking.booking.dto.RegisterRequest;
import ru.mifi.hotelbooking.booking.exception.ConflictException;
import ru.mifi.hotelbooking.booking.exception.UnauthorizedException;
import ru.mifi.hotelbooking.booking.repository.UserRepository;
import ru.mifi.hotelbooking.booking.service.AuthService;
import ru.mifi.hotelbooking.booking.support.TestSecurityConfig;

/**
 * С прод-{@link SecurityConfig}: срез без него закрыл бы POST дефолтным CSRF, а пути должны быть
 * открыты.
 */
@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, TestSecurityConfig.class})
@ActiveProfiles("test")
class AuthControllerTest {

  private static final AuthResponse TOKEN = AuthResponse.bearer("token-value", 3600);

  @Autowired private MockMvc mockMvc;

  @MockitoBean private AuthService authService;

  /** Зависимость конвертера JWT из импортированного прод-{@code SecurityConfig}. */
  @MockitoBean private UserRepository userRepository;

  @Test
  @DisplayName("Регистрация без токена — 201 с AuthResponse и без заголовка Location")
  void register_valid_returns201WithoutLocation() throws Exception {
    // given
    given(authService.register(new RegisterRequest("alice", "secret123"))).willReturn(TOKEN);

    // when
    ResultActions result = postJson("/api/auth/register", credentials("alice", "secret123"));

    // then
    result
        .andExpect(status().isCreated())
        .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
        .andExpect(jsonPath("$.accessToken").value("token-value"))
        .andExpect(jsonPath("$.tokenType").value("Bearer"))
        .andExpect(jsonPath("$.expiresIn").value(3600));
  }

  @Test
  @DisplayName("Регистрация занятого логина — 409 USERNAME_TAKEN в ErrorDto")
  void register_usernameTaken_returns409() throws Exception {
    // given
    given(authService.register(any())).willThrow(ConflictException.usernameTaken("alice"));

    // when
    ResultActions result = postJson("/api/auth/register", credentials("alice", "secret123"));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.status").value(409))
        .andExpect(jsonPath("$.error").value("USERNAME_TAKEN"))
        .andExpect(jsonPath("$.path").value("/api/auth/register"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"ab", "with space", "", "кириллица"})
  @DisplayName("Регистрация: логин короче 3, с пробелом, пустой или не латиница — 400 username")
  void register_invalidUsername_returns400(String username) throws Exception {
    // given — логин из параметра

    // when
    ResultActions result = postJson("/api/auth/register", credentials(username, "secret123"));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(everyItem(is("username"))));
    verifyNoInteractions(authService);
  }

  @Test
  @DisplayName("Регистрация: пароль короче 8 символов — 400 password")
  void register_shortPassword_returns400() throws Exception {
    // given
    String body = credentials("alice", "short");

    // when
    ResultActions result = postJson("/api/auth/register", body);

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("password"));
    verifyNoInteractions(authService);
  }

  @Test
  @DisplayName("Сообщение Bean Validation на английском и при Accept-Language: ru")
  void register_russianAcceptLanguage_returnsEnglishMessage() throws Exception {
    // given
    String body = credentials("alice", "short");

    // when
    ResultActions result =
        mockMvc.perform(
            post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.ACCEPT_LANGUAGE, "ru")
                .content(body));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].message").value("size must be between 8 and 72"));
  }

  @Test
  @DisplayName("Регистрация: 30 символов кириллицы (60 байт UTF-8) проходят, 40 (80 байт) — 400")
  void register_passwordOver72Bytes_returns400() throws Exception {
    // given
    given(authService.register(any())).willReturn(TOKEN);
    String fits = "ж".repeat(30);
    String tooLong = "ж".repeat(40);

    // when
    ResultActions accepted = postJson("/api/auth/register", credentials("alice", fits));
    ResultActions rejected = postJson("/api/auth/register", credentials("alice", tooLong));

    // then
    accepted.andExpect(status().isCreated());
    rejected
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("password"));
  }

  @Test
  @DisplayName("Вход без токена — 200 с AuthResponse")
  void login_valid_returns200() throws Exception {
    // given
    given(authService.login(new LoginRequest("alice", "secret123"))).willReturn(TOKEN);

    // when
    ResultActions result = postJson("/api/auth/login", credentials("alice", "secret123"));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.accessToken").value("token-value"))
        .andExpect(jsonPath("$.tokenType").value("Bearer"))
        .andExpect(jsonPath("$.expiresIn").value(3600));
  }

  @Test
  @DisplayName("Неверные учётные данные — 401 INVALID_CREDENTIALS в ErrorDto")
  void login_invalidCredentials_returns401() throws Exception {
    // given
    given(authService.login(any())).willThrow(UnauthorizedException.invalidCredentials());

    // when
    ResultActions result = postJson("/api/auth/login", credentials("alice", "wrong-password"));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.status").value(401))
        .andExpect(jsonPath("$.error").value("INVALID_CREDENTIALS"))
        .andExpect(jsonPath("$.message").value("Invalid username or password"));
  }

  @Test
  @DisplayName("Вход с пустым паролем — 400 VALIDATION_FAILED, сервис не вызывается")
  void login_blankPassword_returns400() throws Exception {
    // given
    String body = credentials("alice", " ");

    // when
    ResultActions result = postJson("/api/auth/login", body);

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("password"));
    verifyNoInteractions(authService);
  }

  @Test
  @DisplayName("Битый JSON на входе — 400, а не 401: error-dispatch не закрыт безопасностью")
  void login_malformedBody_returns400() throws Exception {
    // given
    String body = "{";

    // when
    ResultActions result = postJson("/api/auth/login", body);

    // then
    result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("BAD_REQUEST"));
  }

  private ResultActions postJson(String path, String body) throws Exception {
    return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private static String credentials(String username, String password) {
    return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
  }
}
