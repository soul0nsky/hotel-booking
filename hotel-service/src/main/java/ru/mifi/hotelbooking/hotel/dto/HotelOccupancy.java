package ru.mifi.hotelbooking.hotel.dto;

import java.math.BigDecimal;

public record HotelOccupancy(
    Long hotelId, String hotelName, int roomsCount, BigDecimal occupancyRate) {}
