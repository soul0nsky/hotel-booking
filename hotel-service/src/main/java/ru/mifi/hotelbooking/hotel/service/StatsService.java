package ru.mifi.hotelbooking.hotel.service;

import java.time.LocalDate;
import ru.mifi.hotelbooking.hotel.dto.HotelStatsResponse;
import ru.mifi.hotelbooking.hotel.dto.OverallStatsResponse;

/**
 * Загрузка за {@code [from, to)} (ADR-007); {@code null} — значение по умолчанию: {@code to} =
 * сегодня, {@code from} = {@code to} − 30 дней.
 */
public interface StatsService {

  HotelStatsResponse hotelStats(Long hotelId, LocalDate from, LocalDate to);

  OverallStatsResponse overallStats(LocalDate from, LocalDate to);
}
