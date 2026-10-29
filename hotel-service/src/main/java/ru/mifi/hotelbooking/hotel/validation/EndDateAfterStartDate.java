package ru.mifi.hotelbooking.hotel.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Межпольная проверка {@code endDate > startDate}; ошибка привязывается к полю endDate. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = EndDateAfterStartDateValidator.class)
public @interface EndDateAfterStartDate {

  String message() default "endDate must be after startDate";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};
}
