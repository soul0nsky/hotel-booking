package ru.mifi.hotelbooking.hotel.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class EndDateAfterStartDateValidator
    implements ConstraintValidator<EndDateAfterStartDate, DateRange> {

  @Override
  public boolean isValid(DateRange value, ConstraintValidatorContext context) {
    // отсутствие дат ловит @NotNull полей — здесь только их порядок
    if (value == null || value.startDate() == null || value.endDate() == null) {
      return true;
    }
    if (value.endDate().isAfter(value.startDate())) {
      return true;
    }
    // ошибка уровня класса не попала бы в fieldErrors ErrorDto — привязываем её к полю
    context.disableDefaultConstraintViolation();
    context
        .buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
        .addPropertyNode("endDate")
        .addConstraintViolation();
    return false;
  }
}
