package ru.mifi.hotelbooking.hotel.repository;

/** Строка агрегата занятости отеля за период. */
public interface HotelOccupancyView {

  Number getHotelId();

  String getHotelName();

  Number getRoomsCount();

  Number getOccupiedNights();
}
