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
import ru.mifi.hotelbooking.hotel.entity.Hotel;

public interface HotelRepository extends JpaRepository<Hotel, Long> {

  // name приходит экранированным: '!' — escape-символ для % и _ (см. HotelServiceImpl)
  @Query(
      """
      select h from Hotel h
      where (:city is null or lower(h.city) = lower(:city))
        and (:name is null or lower(h.name) like lower(concat('%', :name, '%')) escape '!')
      """)
  Page<Hotel> search(@Param("city") String city, @Param("name") String name, Pageable pageable);

  // номера и резервации удаляет ON DELETE CASCADE схемы, не загружая их в память
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("delete from Hotel h where h.id = :id")
  void deleteHotelById(@Param("id") Long id);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select h from Hotel h where h.id = :id")
  Optional<Hotel> findLockedById(@Param("id") Long id);

  @Query(
      value =
          """
          SELECT h.id AS hotelId, h.name AS hotelName, COUNT(DISTINCT r.id) AS roomsCount,
                 COALESCE(SUM(DATEDIFF('DAY',
                     GREATEST(rr.start_date, CAST(:from AS DATE)),
                     LEAST(rr.end_date, CAST(:to AS DATE)))), 0) AS occupiedNights
          FROM hotels h
          LEFT JOIN rooms r ON r.hotel_id = h.id
          LEFT JOIN room_reservations rr
            ON rr.room_id = r.id AND rr.status = 'ACTIVE'
           AND rr.start_date < :to AND rr.end_date > :from
          GROUP BY h.id, h.name
          ORDER BY h.id
          """,
      nativeQuery = true)
  List<HotelOccupancyView> occupancyByHotels(
      @Param("from") LocalDate from, @Param("to") LocalDate to);
}
