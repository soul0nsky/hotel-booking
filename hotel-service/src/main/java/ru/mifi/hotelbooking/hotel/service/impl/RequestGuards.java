package ru.mifi.hotelbooking.hotel.service.impl;

import java.time.LocalDate;
import java.util.Set;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import ru.mifi.hotelbooking.hotel.exception.BadRequestException;

/** Проверки параметров запроса, которые не выразить аннотациями Bean Validation. */
final class RequestGuards {

  private RequestGuards() {}

  // без белого списка сортировка по произвольному полю дала бы 500 из PropertyReferenceException
  static void requireAllowedSort(Pageable pageable, Set<String> allowed) {
    for (Sort.Order order : pageable.getSort()) {
      if (!allowed.contains(order.getProperty())) {
        throw new BadRequestException(
            "Sorting by '" + order.getProperty() + "' is not supported, allowed: " + allowed);
      }
    }
  }

  static void requireDatePair(LocalDate startDate, LocalDate endDate) {
    if ((startDate == null) != (endDate == null)) {
      throw new BadRequestException("startDate and endDate must be given together");
    }
    if (startDate != null && !endDate.isAfter(startDate)) {
      throw new BadRequestException("endDate must be after startDate");
    }
  }
}
