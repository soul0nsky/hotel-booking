package ru.mifi.hotelbooking.hotel.service.impl;

import java.util.Locale;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

/** Распознавание нарушения UNIQUE по имени ограничения схемы. */
final class ConstraintViolations {

  private ConstraintViolations() {}

  /**
   * Имя берётся у Hibernate; H2 отдаёт его как имя индекса ({@code PUBLIC.UQ_..._INDEX_n}), поэтому
   * сравнение — {@code contains}. Если имени нет, ищем в тексте сообщения СУБД.
   */
  static boolean isViolated(DataIntegrityViolationException ex, String constraint) {
    String expected = constraint.toUpperCase(Locale.ROOT);
    String name = constraintName(ex);
    String haystack = name != null ? name : String.valueOf(ex.getMostSpecificCause().getMessage());
    return haystack.toUpperCase(Locale.ROOT).contains(expected);
  }

  private static String constraintName(Throwable ex) {
    for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
      if (cause instanceof ConstraintViolationException violation) {
        return violation.getConstraintName();
      }
    }
    return null;
  }
}
