package ru.mifi.hotelbooking.booking.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Межпольные правила {@code CreateBookingRequest}: {@code startDate} не раньше сегодня, {@code
 * endDate > startDate}, {@code roomId} обязателен без автоподбора. Ошибка привязывается к полю, а
 * не к объекту — клиент видит, что исправить.
 */
@Documented
@Constraint(validatedBy = ValidBookingRequestValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidBookingRequest {

  String message() default "invalid booking request";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};
}
