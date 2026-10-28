package ru.mifi.hotelbooking.hotel.support;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import ru.mifi.hotelbooking.hotel.entity.Hotel;
import ru.mifi.hotelbooking.hotel.entity.ReservationStatus;
import ru.mifi.hotelbooking.hotel.entity.Room;
import ru.mifi.hotelbooking.hotel.entity.RoomReservation;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;

/** Данные интеграционных тестов: каждый тест готовит свои, не опираясь на сиды. */
@RequiredArgsConstructor
public class TestData {

  private final HotelRepository hotelRepository;
  private final RoomRepository roomRepository;
  private final RoomReservationRepository reservationRepository;
  private final JdbcTemplate jdbcTemplate;

  /** Номера и резервации удаляет ON DELETE CASCADE. */
  public void clear() {
    jdbcTemplate.update("DELETE FROM hotels");
  }

  public Hotel hotel(String name) {
    return hotel(name, "Москва", null);
  }

  /** {@code createdAt = null} — выставит слушатель от бина Clock. */
  public Hotel hotel(String name, String city, Instant createdAt) {
    Hotel hotel = new Hotel();
    hotel.setName(name);
    hotel.setAddress("ул. Тестовая, 1");
    hotel.setCity(city);
    hotel.setCreatedAt(createdAt);
    return hotelRepository.save(hotel);
  }

  public Room room(Hotel hotel, String number, int timesBooked, boolean available) {
    Room room = new Room();
    room.setHotel(hotel);
    room.setNumber(number);
    room.setCapacity(2);
    room.setPricePerNight(new BigDecimal("4500.00"));
    room.setTimesBooked(timesBooked);
    room.setAvailable(available);
    return roomRepository.save(room);
  }

  public RoomReservation reservation(
      Room room, long bookingId, LocalDate start, LocalDate end, ReservationStatus status) {
    RoomReservation reservation = new RoomReservation();
    reservation.setRoom(room);
    reservation.setBookingId(bookingId);
    reservation.setRequestId(bookingId + ":" + room.getId());
    reservation.setStartDate(start);
    reservation.setEndDate(end);
    reservation.setStatus(status);
    return reservationRepository.save(reservation);
  }
}
