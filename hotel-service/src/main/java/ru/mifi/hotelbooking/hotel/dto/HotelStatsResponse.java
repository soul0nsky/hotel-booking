package ru.mifi.hotelbooking.hotel.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Загрузка отеля за {@code [from, to)} по ACTIVE-резервациям (ADR-007). */
public record HotelStatsResponse(
    Long hotelId,
    String hotelName,
    LocalDate from,
    LocalDate to,
    int roomsCount,
    long nightsInPeriod,
    long occupiedRoomNights,
    BigDecimal occupancyRate,
    List<RoomStats> rooms,
    List<RoomRef> idleRooms) {}
