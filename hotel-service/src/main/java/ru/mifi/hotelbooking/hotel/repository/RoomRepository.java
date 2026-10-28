package ru.mifi.hotelbooking.hotel.repository;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.mifi.hotelbooking.hotel.dto.RoomRank;
import ru.mifi.hotelbooking.hotel.entity.Room;

public interface RoomRepository extends JpaRepository<Room, Long> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select r from Room r where r.id = :id")
  Optional<Room> findLockedById(@Param("id") Long id);

  // порядок по id одинаков у всех, кто блокирует несколько номеров, — без взаимных блокировок
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select r from Room r where r.hotel.id = :hotelId order by r.id")
  List<Room> findAllLockedByHotelId(@Param("hotelId") Long hotelId);

  boolean existsByHotelIdAndNumber(Long hotelId, String number);

  boolean existsByHotelIdAndNumberAndIdNot(Long hotelId, String number, Long id);

  @Query(
      """
      select r from Room r
      where r.available = :available
        and (:hotelId is null or r.hotel.id = :hotelId)
        and (:minCapacity is null or r.capacity >= :minCapacity)
      """)
  Page<Room> search(
      @Param("available") boolean available,
      @Param("hotelId") Long hotelId,
      @Param("minCapacity") Integer minCapacity,
      Pageable pageable);

  @Query(
      value =
          """
          select r from Room r
          where r.available = true
            and (:hotelId is null or r.hotel.id = :hotelId)
            and (:minCapacity is null or r.capacity >= :minCapacity)
            and not exists (
              select 1 from RoomReservation rr
              where rr.room = r
                and rr.status = ru.mifi.hotelbooking.hotel.entity.ReservationStatus.ACTIVE
                and rr.startDate < :endDate
                and rr.endDate > :startDate)
          """,
      countQuery =
          """
          select count(r) from Room r
          where r.available = true
            and (:hotelId is null or r.hotel.id = :hotelId)
            and (:minCapacity is null or r.capacity >= :minCapacity)
            and not exists (
              select 1 from RoomReservation rr
              where rr.room = r
                and rr.status = ru.mifi.hotelbooking.hotel.entity.ReservationStatus.ACTIVE
                and rr.startDate < :endDate
                and rr.endDate > :startDate)
          """)
  Page<Room> searchFree(
      @Param("hotelId") Long hotelId,
      @Param("minCapacity") Integer minCapacity,
      @Param("startDate") LocalDate startDate,
      @Param("endDate") LocalDate endDate,
      Pageable pageable);

  // порядок фиксирован контрактом: реже бронируемые первыми, id — для детерминизма при равенстве
  @Query(
      """
      select r from Room r
      where r.available = true
        and (:hotelId is null or r.hotel.id = :hotelId)
        and (:minCapacity is null or r.capacity >= :minCapacity)
        and not exists (
          select 1 from RoomReservation rr
          where rr.room = r
            and rr.status = ru.mifi.hotelbooking.hotel.entity.ReservationStatus.ACTIVE
            and rr.startDate < :endDate
            and rr.endDate > :startDate)
      order by r.timesBooked asc, r.id asc
      """)
  List<Room> recommend(
      @Param("hotelId") Long hotelId,
      @Param("minCapacity") Integer minCapacity,
      @Param("startDate") LocalDate startDate,
      @Param("endDate") LocalDate endDate,
      Pageable limit);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("delete from Room r where r.id = :id")
  void deleteRoomById(@Param("id") Long id);

  // ночи брони в периоде: пересечение [start, end) с [from, to); ACTIVE одного номера не
  // пересекаются (ADR-004), поэтому сумма не считает ночь дважды
  @Query(
      value =
          """
          SELECT r.id AS roomId, r.number AS number, r.times_booked AS timesBooked,
                 r.available AS available,
                 COALESCE(SUM(DATEDIFF('DAY',
                     GREATEST(rr.start_date, CAST(:from AS DATE)),
                     LEAST(rr.end_date, CAST(:to AS DATE)))), 0) AS occupiedNights
          FROM rooms r
          LEFT JOIN room_reservations rr
            ON rr.room_id = r.id AND rr.status = 'ACTIVE'
           AND rr.start_date < :to AND rr.end_date > :from
          WHERE r.hotel_id = :hotelId
          GROUP BY r.id, r.number, r.times_booked, r.available
          ORDER BY r.id
          """,
      nativeQuery = true)
  List<RoomOccupancyView> occupancyByHotel(
      @Param("hotelId") Long hotelId, @Param("from") LocalDate from, @Param("to") LocalDate to);

  @Query(
      """
      select new ru.mifi.hotelbooking.hotel.dto.RoomRank(r.id, r.hotel.id, r.number, r.timesBooked)
      from Room r
      order by r.timesBooked desc, r.id asc
      """)
  List<RoomRank> mostBooked(Pageable limit);

  // анти-топ — кандидаты на простой: номер на ремонте простаивает не из-за спроса
  @Query(
      """
      select new ru.mifi.hotelbooking.hotel.dto.RoomRank(r.id, r.hotel.id, r.number, r.timesBooked)
      from Room r
      where r.available = true
      order by r.timesBooked asc, r.id asc
      """)
  List<RoomRank> leastBooked(Pageable limit);
}
