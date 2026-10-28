package ru.mifi.hotelbooking.hotel.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig.NOW;
import static ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig.TODAY;

import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import ru.mifi.hotelbooking.hotel.dto.HotelRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomPatchRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomRequest;
import ru.mifi.hotelbooking.hotel.entity.Hotel;
import ru.mifi.hotelbooking.hotel.entity.ReservationStatus;
import ru.mifi.hotelbooking.hotel.entity.Room;
import ru.mifi.hotelbooking.hotel.exception.DomainException;
import ru.mifi.hotelbooking.hotel.exception.ErrorCode;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;
import ru.mifi.hotelbooking.hotel.service.HotelService;
import ru.mifi.hotelbooking.hotel.service.RoomService;
import ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig;
import ru.mifi.hotelbooking.hotel.support.TestData;

/** Создание, уникальность номера и удаление с проверкой занятости — на настоящей схеме. */
@SpringBootTest
@ActiveProfiles("test")
@Import(FixedClockTestConfig.class)
class HotelRoomLifecycleIntegrationTest {

  @Autowired private HotelService hotelService;
  @Autowired private RoomService roomService;
  @Autowired private HotelRepository hotelRepository;
  @Autowired private RoomRepository roomRepository;
  @Autowired private RoomReservationRepository reservationRepository;
  @Autowired private JdbcTemplate jdbcTemplate;

  private TestData data;
  private Hotel hotel;

  @BeforeEach
  void setUp() {
    data = new TestData(hotelRepository, roomRepository, reservationRepository, jdbcTemplate);
    data.clear();
    hotel = data.hotel("Тестовый");
  }

  @Test
  @DisplayName("createdAt отеля ставится от бина Clock, а не DEFAULT базы")
  void createHotel_setsCreatedAtFromClock() {
    // when
    var created = hotelService.create(new HotelRequest("Новый", "ул. Новая, 1", "Казань"));

    // then
    assertThat(created.createdAt()).isEqualTo(NOW);
    assertThat(hotelRepository.findById(created.id()).orElseThrow().getCreatedAt()).isEqualTo(NOW);
  }

  @Test
  @DisplayName("Номер с тем же number в том же отеле — 409 ROOM_NUMBER_TAKEN; в другом — можно")
  void createRoom_duplicateNumber_conflictsOnlyWithinHotel() {
    // given
    data.room(hotel, "101", 0, true);
    Hotel other = data.hotel("Другой");

    // when
    var sameHotel = request(hotel.getId(), "101");
    var created = roomService.create(request(other.getId(), "101"));

    // then
    assertThatThrownBy(() -> roomService.create(sameHotel))
        .extracting(ex -> ((DomainException) ex).getCode())
        .isEqualTo(ErrorCode.ROOM_NUMBER_TAKEN);
    assertThat(created.hotelId()).isEqualTo(other.getId());
    assertThat(created.available()).isTrue();
  }

  @Test
  @DisplayName("PATCH номера на чужой number того же отеля — 409, на свой же — 200")
  void updateRoom_numberOfAnotherRoom_conflicts() {
    // given
    Room first = data.room(hotel, "101", 0, true);
    data.room(hotel, "102", 0, true);

    // when
    var sameNumber = roomService.update(first.getId(), new RoomPatchRequest("101", 3, null, null));

    // then
    assertThat(sameNumber.capacity()).isEqualTo(3);
    assertThatThrownBy(
            () -> roomService.update(first.getId(), new RoomPatchRequest("102", null, null, null)))
        .extracting(ex -> ((DomainException) ex).getCode())
        .isEqualTo(ErrorCode.ROOM_NUMBER_TAKEN);
  }

  @Test
  @DisplayName("DELETE номера с будущей ACTIVE-бронью — 409, номер и бронь на месте")
  void deleteRoom_futureActiveReservation_returns409() {
    // given
    Room room = data.room(hotel, "101", 1, true);
    data.reservation(room, 2, TODAY.plusDays(10), TODAY.plusDays(13), ReservationStatus.ACTIVE);

    // when / then
    assertThatThrownBy(() -> roomService.delete(room.getId()))
        .extracting(ex -> ((DomainException) ex).getCode())
        .isEqualTo(ErrorCode.ROOM_HAS_ACTIVE_RESERVATIONS);
    assertThat(roomRepository.existsById(room.getId())).isTrue();
    assertThat(reservationRepository.count()).isEqualTo(1);
  }

  @Test
  @DisplayName("DELETE номера, чья бронь закончилась сегодня или в прошлом, — удаляется с бронями")
  void deleteRoom_pastReservations_deletesWithCascade() {
    // given
    Room room = data.room(hotel, "101", 2, true);
    data.reservation(room, 1, TODAY.minusDays(20), TODAY.minusDays(17), ReservationStatus.ACTIVE);
    data.reservation(room, 2, TODAY.minusDays(2), TODAY, ReservationStatus.ACTIVE);
    data.reservation(room, 3, TODAY.plusDays(5), TODAY.plusDays(7), ReservationStatus.RELEASED);

    // when
    roomService.delete(room.getId());

    // then
    assertThat(roomRepository.existsById(room.getId())).isFalse();
    assertThat(reservationRepository.count()).isZero();
  }

  @Test
  @DisplayName("DELETE отеля с будущей ACTIVE-бронью в любом номере — 409, ничего не удалено")
  void deleteHotel_activeReservation_returns409() {
    // given
    data.room(hotel, "101", 0, true);
    Room busy = data.room(hotel, "102", 1, true);
    data.reservation(busy, 6, TODAY.plusDays(3), TODAY.plusDays(6), ReservationStatus.ACTIVE);

    // when / then
    assertThatThrownBy(() -> hotelService.delete(hotel.getId()))
        .extracting(ex -> ((DomainException) ex).getCode())
        .isEqualTo(ErrorCode.HOTEL_HAS_ACTIVE_RESERVATIONS);
    assertThat(hotelRepository.existsById(hotel.getId())).isTrue();
    assertThat(roomRepository.count()).isEqualTo(2);
  }

  @Test
  @DisplayName("DELETE отеля без будущих броней удаляет отель, номера и резервации каскадом")
  void deleteHotel_noActiveReservations_cascades() {
    // given
    Room room = data.room(hotel, "101", 1, true);
    data.reservation(room, 1, TODAY.minusDays(5), TODAY.minusDays(3), ReservationStatus.ACTIVE);
    Hotel other = data.hotel("Другой");
    data.room(other, "101", 0, true);

    // when
    hotelService.delete(hotel.getId());

    // then
    assertThat(hotelRepository.existsById(hotel.getId())).isFalse();
    assertThat(roomRepository.count()).isEqualTo(1);
    assertThat(reservationRepository.count()).isZero();
  }

  private static RoomRequest request(Long hotelId, String number) {
    return new RoomRequest(hotelId, number, 2, new BigDecimal("4500.00"), null);
  }
}
