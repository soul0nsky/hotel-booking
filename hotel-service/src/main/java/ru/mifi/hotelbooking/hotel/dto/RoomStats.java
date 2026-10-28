package ru.mifi.hotelbooking.hotel.dto;

import java.math.BigDecimal;

public record RoomStats(
    Long roomId,
    String number,
    Integer timesBooked,
    long occupiedNights,
    BigDecimal occupancyRate) {}
