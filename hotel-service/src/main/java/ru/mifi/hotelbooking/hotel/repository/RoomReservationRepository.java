package ru.mifi.hotelbooking.hotel.repository;

import java.time.LocalDate;
import org.springframework.data.jpa.repository.JpaRepository;
import ru.mifi.hotelbooking.hotel.entity.ReservationStatus;
import ru.mifi.hotelbooking.hotel.entity.RoomReservation;

public interface RoomReservationRepository extends JpaRepository<RoomReservation, Long> {

  boolean existsByRoomIdAndStatusAndEndDateAfter(
      Long roomId, ReservationStatus status, LocalDate date);

  boolean existsByRoomHotelIdAndStatusAndEndDateAfter(
      Long hotelId, ReservationStatus status, LocalDate date);

  long countByRoomIdAndStatus(Long roomId, ReservationStatus status);
}
