package ru.mifi.hotelbooking.booking.exception;

import lombok.Getter;

/** Ошибка бизнес-правила: несёт код (а через него — статус) для {@link ErrorDto}. */
@Getter
public abstract class DomainException extends RuntimeException {

  private final ErrorCode code;

  protected DomainException(ErrorCode code, String message) {
    super(message);
    this.code = code;
  }
}
