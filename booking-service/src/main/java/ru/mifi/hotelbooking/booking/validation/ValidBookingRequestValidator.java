package ru.mifi.hotelbooking.booking.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.time.Clock;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import ru.mifi.hotelbooking.booking.dto.CreateBookingRequest;

/**
 * Экземпляр создаёт Spring ({@code SpringConstraintValidatorFactory}) — поэтому есть {@link Clock}.
 */
@RequiredArgsConstructor
public class ValidBookingRequestValidator
    implements ConstraintValidator<ValidBookingRequest, CreateBookingRequest> {

  private final Clock clock;

  @Override
  public boolean isValid(CreateBookingRequest request, ConstraintValidatorContext context) {
    if (request == null) {
      return true;
    }
    context.disableDefaultConstraintViolation();
    boolean valid = true;
    // null-даты отвергает @NotNull на поле — второе сообщение о том же не нужно.
    if (request.startDate() != null && request.startDate().isBefore(LocalDate.now(clock))) {
      valid = reject(context, "startDate", "must be today or in the future");
    }
    if (request.startDate() != null
        && request.endDate() != null
        && !request.endDate().isAfter(request.startDate())) {
      valid = reject(context, "endDate", "must be after startDate");
    }
    if (!request.autoSelect() && request.roomId() == null) {
      valid = reject(context, "roomId", "must not be null when autoSelect is false");
    }
    return valid;
  }

  private static boolean reject(ConstraintValidatorContext context, String field, String message) {
    context
        .buildConstraintViolationWithTemplate(message)
        .addPropertyNode(field)
        .addConstraintViolation();
    return false;
  }
}
