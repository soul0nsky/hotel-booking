package ru.mifi.hotelbooking.booking.service;

import ru.mifi.hotelbooking.booking.dto.AuthResponse;
import ru.mifi.hotelbooking.booking.dto.LoginRequest;
import ru.mifi.hotelbooking.booking.dto.RegisterRequest;

/** Самостоятельная регистрация и вход: оба сразу выдают access-токен. */
public interface AuthService {

  /** Создаёт пользователя с ролью USER; занятый логин — {@code USERNAME_TAKEN}. */
  AuthResponse register(RegisterRequest request);

  /** Неизвестный логин и неверный пароль — одинаковый {@code INVALID_CREDENTIALS}. */
  AuthResponse login(LoginRequest request);
}
