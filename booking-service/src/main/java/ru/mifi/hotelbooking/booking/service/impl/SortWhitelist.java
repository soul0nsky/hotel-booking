package ru.mifi.hotelbooking.booking.service.impl;

import java.util.Set;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import ru.mifi.hotelbooking.booking.exception.BadRequestException;

/** Сортировка только по разрешённым полям эндпойнта: прочее — 400, а не утечка схемы. */
final class SortWhitelist {

  private SortWhitelist() {}

  static void check(Pageable pageable, Set<String> allowed) {
    for (Sort.Order order : pageable.getSort()) {
      if (!allowed.contains(order.getProperty())) {
        throw new BadRequestException(
            "Sorting by '" + order.getProperty() + "' is not supported, allowed: " + allowed);
      }
    }
  }
}
