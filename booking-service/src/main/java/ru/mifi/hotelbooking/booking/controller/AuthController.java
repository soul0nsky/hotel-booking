package ru.mifi.hotelbooking.booking.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.mifi.hotelbooking.booking.dto.AuthResponse;
import ru.mifi.hotelbooking.booking.dto.LoginRequest;
import ru.mifi.hotelbooking.booking.dto.RegisterRequest;
import ru.mifi.hotelbooking.booking.exception.ErrorDto;
import ru.mifi.hotelbooking.booking.service.AuthService;

@Tag(name = "Auth", description = "Регистрация и вход — без токена")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@SecurityRequirements
@ApiResponse(
    responseCode = "400",
    description = "VALIDATION_FAILED / BAD_REQUEST",
    content = @Content(schema = @Schema(implementation = ErrorDto.class)))
public class AuthController {

  private final AuthService authService;

  /**
   * 201 без {@code Location} (README контрактов): {@code /api/users/{id}} самому пользователю
   * закрыт.
   */
  @Operation(summary = "Регистрация с ролью USER; сразу возвращает токен")
  @ApiResponse(responseCode = "201", description = "Пользователь создан, токен выдан")
  @ApiResponse(
      responseCode = "409",
      description = "USERNAME_TAKEN",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PostMapping("/register")
  @ResponseStatus(HttpStatus.CREATED)
  public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
    return authService.register(request);
  }

  @Operation(summary = "Вход по логину и паролю")
  @ApiResponse(responseCode = "200", description = "Токен выдан")
  @ApiResponse(
      responseCode = "401",
      description = "INVALID_CREDENTIALS — неизвестный логин или неверный пароль",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PostMapping("/login")
  public AuthResponse login(@Valid @RequestBody LoginRequest request) {
    return authService.login(request);
  }
}
