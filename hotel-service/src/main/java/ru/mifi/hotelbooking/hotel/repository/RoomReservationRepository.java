package ru.mifi.hotelbooking.hotel.repository;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.mifi.hotelbooking.hotel.entity.ReservationStatus;
import ru.mifi.hotelbooking.hotel.entity.RoomReservation;

public interface RoomReservationRepository extends JpaRepository<RoomReservation, Long> {

  boolean existsByRoomIdAndStatusAndEndDateAfter(
      Long roomId, ReservationStatus status, LocalDate date);

  boolean existsByRoomHotelIdAndStatusAndEndDateAfter(
      Long hotelId, ReservationStatus status, LocalDate date);

  long countByRoomIdAndStatus(Long roomId, ReservationStatus status);

  Optional<RoomReservation> findByRequestId(String requestId);

  // полуоткрытые интервалы: выезд в день заезда другой брони — не пересечение
  @Query(
      """
      select count(rr) > 0 from RoomReservation rr
      where rr.room.id = :roomId
        and rr.status = ru.mifi.hotelbooking.hotel.entity.ReservationStatus.ACTIVE
        and rr.startDate < :endDate
        and rr.endDate > :startDate
      """)
  boolean existsActiveOverlap(
      @Param("roomId") Long roomId,
      @Param("startDate") LocalDate startDate,
      @Param("endDate") LocalDate endDate);
}
