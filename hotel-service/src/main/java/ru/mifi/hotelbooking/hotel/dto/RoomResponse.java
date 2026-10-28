package ru.mifi.hotelbooking.hotel.dto;

import java.math.BigDecimal;

public record RoomResponse(
    Long id,
    Long hotelId,
    String number,
    Integer capacity,
    BigDecimal pricePerNight,
    Boolean available,
    Integer timesBooked) {}
