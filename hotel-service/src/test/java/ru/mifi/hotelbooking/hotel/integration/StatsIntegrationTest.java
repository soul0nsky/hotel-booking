package ru.mifi.hotelbooking.hotel.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig.TODAY;

import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import ru.mifi.hotelbooking.hotel.dto.HotelOccupancy;
import ru.mifi.hotelbooking.hotel.dto.RoomRank;
import ru.mifi.hotelbooking.hotel.dto.RoomRef;
import ru.mifi.hotelbooking.hotel.dto.RoomStats;
import ru.mifi.hotelbooking.hotel.entity.Hotel;
import ru.mifi.hotelbooking.hotel.entity.ReservationStatus;
import ru.mifi.hotelbooking.hotel.entity.Room;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;
import ru.mifi.hotelbooking.hotel.service.StatsService;
import ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig;
import ru.mifi.hotelbooking.hotel.support.TestData;

/**
 * Агрегаты загрузки на настоящей схеме H2. «Сегодня» — 2026-11-01, период по умолчанию —
 * [2026-10-02, 2026-11-01), 30 ночей.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(FixedClockTestConfig.class)
class StatsIntegrationTest {

  @Autowired private StatsService statsService;
  @Autowired private HotelRepository hotelRepository;
  @Autowired private RoomRepository roomRepository;
  @Autowired private RoomReservationRepository reservationRepository;
  @Autowired private JdbcTemplate jdbcTemplate;

  private Hotel north;
  private Room busy;
  private Room futureOnly;
  private Room never;
  private Room repair;
  private Room top;
  private Room middle;
  private Room once;

  @BeforeEach
  void setUp() {
    TestData data =
        new TestData(hotelRepository, roomRepository, reservationRepository, jdbcTemplate);
    data.clear();
    north = data.hotel("Северная звезда");
    busy = data.room(north, "101", 3, true);
    futureOnly = data.room(north, "102", 1, true);
    never = data.room(north, "103", 0, true);
    repair = data.room(north, "104", 0, false);
    Hotel neva = data.hotel("Невский берег");
    top = data.room(neva, "201", 5, true);
    middle = data.room(neva, "202", 2, true);
    once = data.room(neva, "203", 1, true);
    data.hotel("Пустой");

    // 101: 3 ночи внутри, 2 ночи до конца периода, 2 ночи от начала периода = 7
    data.reservation(busy, 1, day(-20), day(-17), ReservationStatus.ACTIVE);
    data.reservation(busy, 2, day(-2), day(3), ReservationStatus.ACTIVE);
    data.reservation(busy, 3, day(-40), day(-28), ReservationStatus.ACTIVE);
    // 102: только будущая бронь и снятая в периоде — простаивает
    data.reservation(futureOnly, 4, day(5), day(7), ReservationStatus.ACTIVE);
    data.reservation(futureOnly, 5, day(-10), day(-5), ReservationStatus.RELEASED);
    // 201: 5 ночей
    data.reservation(top, 6, day(-10), day(-5), ReservationStatus.ACTIVE);
  }

  @Test
  @DisplayName("Отель за период по умолчанию: ночи, загрузка 4 знака, номера по id, простаивающие")
  void hotelStats_defaultPeriod_aggregatesActiveNights() {
    // when
    var stats = statsService.hotelStats(north.getId(), null, null);

    // then
    assertThat(stats.hotelName()).isEqualTo("Северная звезда");
    assertThat(stats.from()).isEqualTo(day(-30));
    assertThat(stats.to()).isEqualTo(TODAY);
    assertThat(stats.roomsCount()).isEqualTo(4);
    assertThat(stats.nightsInPeriod()).isEqualTo(30);
    assertThat(stats.occupiedRoomNights()).isEqualTo(7);
    assertThat(stats.occupancyRate()).hasToString("0.0583"); // 7 / (4 × 30)
    assertThat(stats.rooms())
        .extracting(RoomStats::roomId, RoomStats::occupiedNights, RoomStats::timesBooked)
        .containsExactly(
            tuple(busy.getId(), 7L, 3),
            tuple(futureOnly.getId(), 0L, 1),
            tuple(never.getId(), 0L, 0),
            tuple(repair.getId(), 0L, 0));
    assertThat(stats.rooms().get(0).occupancyRate()).hasToString("0.2333");
    assertThat(stats.rooms().get(1).occupancyRate()).hasToString("0.0000");
    // номер на ремонте не простаивает по спросу — его в списке нет
    assertThat(stats.idleRooms())
        .extracting(RoomRef::number)
        .containsExactly(futureOnly.getNumber(), never.getNumber());
  }

  @Test
  @DisplayName("Свой период [from, to): бронь, уходящая за to, обрезается по to")
  void hotelStats_customPeriod_clipsReservationsToPeriod() {
    // when
    var stats = statsService.hotelStats(north.getId(), day(-7), day(3));

    // then
    assertThat(stats.nightsInPeriod()).isEqualTo(10);
    assertThat(stats.occupiedRoomNights()).isEqualTo(5);
    assertThat(stats.occupancyRate()).hasToString("0.1250");
    assertThat(stats.idleRooms()).extracting(RoomRef::roomId).doesNotContain(busy.getId());
  }

  @Test
  @DisplayName("Сводка: загрузка всех и каждого отеля, пустой отель — 0; топ и анти-топ 5")
  void overallStats_defaultPeriod_ranksRooms() {
    // when
    var stats = statsService.overallStats(null, null);

    // then
    assertThat(stats.totalOccupancyRate()).hasToString("0.0571"); // 12 / (7 × 30)
    assertThat(stats.hotels())
        .extracting(HotelOccupancy::hotelName, HotelOccupancy::roomsCount)
        .containsExactly(
            tuple("Северная звезда", 4), tuple("Невский берег", 3), tuple("Пустой", 0));
    assertThat(stats.hotels())
        .extracting(hotel -> hotel.occupancyRate().toString())
        .containsExactly("0.0583", "0.0556", "0.0000");
    // times_booked DESC, id ASC: у 102 и 203 по 1 — раньше создан 102
    assertThat(stats.mostBooked())
        .extracting(RoomRank::roomId)
        .containsExactly(
            top.getId(), busy.getId(), middle.getId(), futureOnly.getId(), once.getId());
    // times_booked ASC, id ASC, только available = true: 104 на ремонте исключён
    assertThat(stats.leastBooked())
        .extracting(RoomRank::roomId)
        .containsExactly(
            never.getId(), futureOnly.getId(), once.getId(), middle.getId(), busy.getId());
    assertThat(stats.mostBooked().get(0).hotelId()).isEqualTo(top.getHotel().getId());
  }

  private static LocalDate day(int offset) {
    return TODAY.plusDays(offset);
  }
}
