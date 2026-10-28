package ru.mifi.hotelbooking.booking.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = "eureka.client.enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthControllerTest {

  @Autowired private MockMvc mockMvc;

  @Test
  @DisplayName("Вход spike-user без токена выдаёт Bearer-токен на 3600 секунд")
  void login_validCredentials_returnsToken() throws Exception {
    // given
    String body = "{\"username\":\"spike-user\",\"password\":\"spike\"}";

    // when
    ResultActions result =
        mockMvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.accessToken").isNotEmpty())
        .andExpect(jsonPath("$.tokenType").value("Bearer"))
        .andExpect(jsonPath("$.expiresIn").value(3600));
  }

  @ParameterizedTest
  @CsvSource({"spike-user,wrong", "nobody,spike"})
  @DisplayName("Неверный пароль или неизвестный пользователь — 401 без токена")
  void login_invalidCredentials_returns401(String username, String password) throws Exception {
    // given
    String body = "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";

    // when
    ResultActions result =
        mockMvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body));

    // then
    result.andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("Битый JSON на входе — 400, а не 401: error-dispatch не закрыт безопасностью")
  void login_malformedBody_returns400() throws Exception {
    // given
    String body = "{";

    // when
    ResultActions result =
        mockMvc.perform(
            post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body));

    // then
    result.andExpect(status().isBadRequest());
  }
}
