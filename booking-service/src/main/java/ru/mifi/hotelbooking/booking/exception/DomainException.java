package ru.mifi.hotelbooking.booking.exception;

import java.util.List;
import lombok.Getter;

/** Ошибка бизнес-правила: несёт код (а через него — статус) для {@link ErrorDto}. */
@Getter
public abstract class DomainException extends RuntimeException {

  private final ErrorCode code;

  protected DomainException(ErrorCode code, String message) {
    super(message);
    this.code = code;
  }

  /**
   * Ошибки полей для {@link ErrorDto#fieldErrors()}; {@code null} — поле в ответ не попадает (у
   * всех, кроме {@code VALIDATION_FAILED}).
   */
  public List<FieldErrorDto> getFieldErrors() {
    return null;
  }
}
