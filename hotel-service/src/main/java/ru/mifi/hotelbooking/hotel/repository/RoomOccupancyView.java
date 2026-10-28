package ru.mifi.hotelbooking.hotel.repository;

/** Строка агрегата занятости номера за период; числа — {@link Number}: тип SUM зависит от СУБД. */
public interface RoomOccupancyView {

  Number getRoomId();

  String getNumber();

  Number getTimesBooked();

  Boolean getAvailable();

  Number getOccupiedNights();
}
