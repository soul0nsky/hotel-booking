package ru.mifi.hotelbooking.hotel.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record OverallStatsResponse(
    LocalDate from,
    LocalDate to,
    BigDecimal totalOccupancyRate,
    List<HotelOccupancy> hotels,
    List<RoomRank> mostBooked,
    List<RoomRank> leastBooked) {}
