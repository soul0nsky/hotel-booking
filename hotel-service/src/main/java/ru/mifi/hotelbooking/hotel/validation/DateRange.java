package ru.mifi.hotelbooking.hotel.validation;

import java.time.LocalDate;

/** Запрос с периодом {@code [startDate, endDate)} — для {@link EndDateAfterStartDate}. */
public interface DateRange {

  LocalDate startDate();

  LocalDate endDate();
}
