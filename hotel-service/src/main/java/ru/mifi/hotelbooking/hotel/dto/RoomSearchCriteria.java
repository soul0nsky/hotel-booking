package ru.mifi.hotelbooking.hotel.dto;

import java.time.LocalDate;

/** Фильтры {@code GET /api/rooms} и {@code /recommend}; null — фильтр не задан. */
public record RoomSearchCriteria(
    Long hotelId, Integer minCapacity, boolean available, LocalDate startDate, LocalDate endDate) {}
