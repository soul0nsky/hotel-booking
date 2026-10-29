package ru.mifi.hotelbooking.hotel.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class ConstraintViolationsTest {

  private static final String REQUEST_ID_CONSTRAINT = "UQ_RESERVATIONS_REQUEST";

  @Test
  @DisplayName("Имя ограничения у Hibernate (индекс H2) содержит искомое — нарушение распознано")
  void isViolated_hibernateConstraintNameContainsConstraint_returnsTrue() {
    // given
    var ex = hibernateViolation("PUBLIC.UQ_RESERVATIONS_REQUEST_INDEX_A", "unique violation");

    // when
    boolean violated = ConstraintViolations.isViolated(ex, REQUEST_ID_CONSTRAINT);

    // then
    assertThat(violated).isTrue();
  }

  @Test
  @DisplayName("Имя ограничения в нижнем регистре сравнивается без учёта регистра")
  void isViolated_lowerCaseConstraintName_returnsTrue() {
    // given
    var ex = hibernateViolation("public.uq_reservations_request_index_a", "unique violation");

    // when
    boolean violated = ConstraintViolations.isViolated(ex, REQUEST_ID_CONSTRAINT);

    // then
    assertThat(violated).isTrue();
  }

  @Test
  @DisplayName("Имя чужого ограничения у Hibernate — нарушение не распознано")
  void isViolated_hibernateForeignConstraintName_returnsFalse() {
    // given
    var ex = hibernateViolation("PUBLIC.UQ_ROOMS_HOTEL_NUMBER_INDEX_4", "unique violation");

    // when
    boolean violated = ConstraintViolations.isViolated(ex, REQUEST_ID_CONSTRAINT);

    // then
    assertThat(violated).isFalse();
  }

  @Test
  @DisplayName("Hibernate не назвал ограничение — ищем его в тексте сообщения СУБД")
  void isViolated_hibernateWithoutName_fallsBackToMessage() {
    // given
    var ex =
        hibernateViolation(null, "Unique index violation: PUBLIC.UQ_RESERVATIONS_REQUEST_INDEX_A");

    // when
    boolean violated = ConstraintViolations.isViolated(ex, REQUEST_ID_CONSTRAINT);

    // then
    assertThat(violated).isTrue();
  }

  @Test
  @DisplayName("Нет исключения Hibernate в цепочке — ищем ограничение в тексте SQLException")
  void isViolated_plainSqlExceptionWithConstraintText_returnsTrue() {
    // given
    var ex =
        new DataIntegrityViolationException(
            "dup", new SQLException("Unique index violation: PUBLIC.UQ_RESERVATIONS_REQUEST"));

    // when
    boolean violated = ConstraintViolations.isViolated(ex, REQUEST_ID_CONSTRAINT);

    // then
    assertThat(violated).isTrue();
  }

  @Test
  @DisplayName("В тексте SQLException другое ограничение — нарушение не распознано")
  void isViolated_plainSqlExceptionWithForeignText_returnsFalse() {
    // given
    var ex =
        new DataIntegrityViolationException(
            "dup",
            new SQLException("Unique index violation: PUBLIC.UQ_ROOMS_HOTEL_NUMBER_INDEX_4"));

    // when
    boolean violated = ConstraintViolations.isViolated(ex, REQUEST_ID_CONSTRAINT);

    // then
    assertThat(violated).isFalse();
  }

  private static DataIntegrityViolationException hibernateViolation(
      String constraintName, String sqlMessage) {
    var hibernate =
        new ConstraintViolationException("dup", new SQLException(sqlMessage), constraintName);
    return new DataIntegrityViolationException("dup", hibernate);
  }
}
