package ru.mifi.hotelbooking.booking.client.dto;

import java.math.BigDecimal;

/** Копия {@code RoomResponse} Hotel (api-booking.md §recommendations): общего модуля нет. */
public record RoomResponse(
    Long id,
    Long hotelId,
    String number,
    Integer capacity,
    BigDecimal pricePerNight,
    Boolean available,
    Integer timesBooked) {}
