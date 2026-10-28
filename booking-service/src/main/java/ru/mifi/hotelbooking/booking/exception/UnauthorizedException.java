package ru.mifi.hotelbooking.booking.exception;

public class UnauthorizedException extends DomainException {

  public UnauthorizedException(ErrorCode code, String message) {
    super(code, message);
  }

  /**
   * Одно сообщение для неизвестного логина и неверного пароля: какие логины есть, не раскрываем.
   */
  public static UnauthorizedException invalidCredentials() {
    return new UnauthorizedException(ErrorCode.INVALID_CREDENTIALS, "Invalid username or password");
  }
}
