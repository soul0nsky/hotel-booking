package ru.mifi.hotelbooking.gateway.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;

class ErrorCodeTest {

  @ParameterizedTest(name = "{0} -> {1}")
  @CsvSource({
    "BAD_REQUEST, BAD_REQUEST",
    "UNAUTHORIZED, UNAUTHORIZED",
    "FORBIDDEN, FORBIDDEN",
    "NOT_FOUND, NOT_FOUND",
    "METHOD_NOT_ALLOWED, METHOD_NOT_ALLOWED",
    "UNSUPPORTED_MEDIA_TYPE, UNSUPPORTED_MEDIA_TYPE",
    "SERVICE_UNAVAILABLE, SERVICE_UNAVAILABLE"
  })
  @DisplayName("Явно поддерживаемые статусы дают одноимённый код")
  void forStatus_explicitStatus_returnsSameNamedCode(HttpStatus status, ErrorCode expected) {
    // when
    ErrorCode code = ErrorCode.forStatus(status);

    // then
    assertThat(code).isEqualTo(expected);
  }

  @ParameterizedTest(name = "{0} -> {1}")
  @CsvSource({"I_AM_A_TEAPOT, BAD_REQUEST", "BAD_GATEWAY, INTERNAL_ERROR"})
  @DisplayName("Прочие 4xx — BAD_REQUEST, прочие 5xx — INTERNAL_ERROR")
  void forStatus_otherStatus_fallsBackByClass(HttpStatus status, ErrorCode expected) {
    // when
    ErrorCode code = ErrorCode.forStatus(status);

    // then
    assertThat(code).isEqualTo(expected);
  }
}
