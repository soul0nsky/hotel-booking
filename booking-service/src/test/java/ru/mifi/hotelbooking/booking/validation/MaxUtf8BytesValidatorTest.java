package ru.mifi.hotelbooking.booking.validation;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MaxUtf8BytesValidatorTest {

  private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

  record Holder(@MaxUtf8Bytes(72) String value) {}

  @Test
  @DisplayName("Ровно 72 байта (36 кириллических символов) — допустимо")
  void isValid_exactly72Bytes_valid() {
    // given
    var holder = new Holder("ж".repeat(36));

    // when
    var violations = validator.validate(holder);

    // then
    assertThat(violations).isEmpty();
  }

  @Test
  @DisplayName("73 байта — нарушение, хотя символов всего 37")
  void isValid_73Bytes_invalid() {
    // given
    var holder = new Holder("ж".repeat(36) + "a");

    // when
    var violations = validator.validate(holder);

    // then
    assertThat(violations)
        .singleElement()
        .satisfies(v -> assertThat(v.getMessage()).isEqualTo("must not exceed 72 bytes in UTF-8"));
  }

  @Test
  @DisplayName("null не проверяется — это забота @NotBlank")
  void isValid_null_valid() {
    // given
    var holder = new Holder(null);

    // when
    var violations = validator.validate(holder);

    // then
    assertThat(violations).isEmpty();
  }
}
