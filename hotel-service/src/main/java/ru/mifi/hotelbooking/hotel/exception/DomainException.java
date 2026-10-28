package ru.mifi.hotelbooking.hotel.exception;

import lombok.Getter;

/**
 * Ошибка бизнес-правила: несёт машинный код, по которому GlobalExceptionHandler выбирает статус.
 */
@Getter
public abstract class DomainException extends RuntimeException {

  private final ErrorCode code;

  protected DomainException(ErrorCode code, String message) {
    super(message);
    this.code = code;
  }
}
