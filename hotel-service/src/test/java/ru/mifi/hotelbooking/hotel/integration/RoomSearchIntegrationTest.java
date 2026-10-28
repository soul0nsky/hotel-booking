package ru.mifi.hotelbooking.hotel.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig.TODAY;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import ru.mifi.hotelbooking.hotel.dto.RoomResponse;
import ru.mifi.hotelbooking.hotel.dto.RoomSearchCriteria;
import ru.mifi.hotelbooking.hotel.entity.Hotel;
import ru.mifi.hotelbooking.hotel.entity.ReservationStatus;
import ru.mifi.hotelbooking.hotel.entity.Room;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;
import ru.mifi.hotelbooking.hotel.service.RoomService;
import ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig;
import ru.mifi.hotelbooking.hotel.support.TestData;

/** Свободные номера и рекомендации на настоящей схеме Flyway (H2), без сидов. */
@SpringBootTest
@ActiveProfiles("test")
@Import(FixedClockTestConfig.class)
class RoomSearchIntegrationTest {

  private static final PageRequest BY_ID = PageRequest.of(0, 20, Sort.by("id"));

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

  @ParameterizedTest(name = "бронь [+10, +13), запрос [+{0}, +{1}) -> свободен: {2}")
  @CsvSource({
    "13, 15, true", // заезд в день выезда — полуоткрытый интервал не пересекается
    "8, 10, true", // выезд в день заезда
    "12, 14, false",
    "9, 11, false",
    "11, 12, false", // целиком внутри
    "9, 14, false" // накрывает целиком
  })
  @DisplayName("Пересечение дат — полуоткрытый интервал [startDate, endDate)")
  void findAll_withDates_usesHalfOpenOverlap(int startOffset, int endOffset, boolean free) {
    // given
    Room room = data.room(hotel, "101", 1, true);
    data.reservation(room, 1, day(10), day(13), ReservationStatus.ACTIVE);

    // when
    var page =
        roomService.findAll(
            new RoomSearchCriteria(hotel.getId(), null, true, day(startOffset), day(endOffset)),
            BY_ID);

    // then
    assertThat(page.content().stream().map(RoomResponse::id).toList().contains(room.getId()))
        .isEqualTo(free);
  }

  @Test
  @DisplayName("hotelId отсекает номера чужого отеля — с датами и без")
  void findAll_byHotelId_excludesOtherHotelsRooms() {
    // given
    Room own = data.room(hotel, "101", 0, true);
    Hotel other = data.hotel("Другой");
    data.room(other, "101", 0, true);

    // when
    var withoutDates =
        roomService.findAll(new RoomSearchCriteria(hotel.getId(), null, true, null, null), BY_ID);
    var withDates =
        roomService.findAll(
            new RoomSearchCriteria(hotel.getId(), null, true, day(1), day(2)), BY_ID);

    // then
    assertThat(withoutDates.content()).extracting(RoomResponse::id).containsExactly(own.getId());
    assertThat(withDates.content()).extracting(RoomResponse::id).containsExactly(own.getId());
  }

  @Test
  @DisplayName("available=false с одной датой из пары — не 400: даты игнорируются")
  void findAll_unavailableWithIncompleteDatePair_ignoresDates() {
    // given
    Room repair = data.room(hotel, "102", 0, false);

    // when
    var page =
        roomService.findAll(
            new RoomSearchCriteria(hotel.getId(), null, false, null, day(2)), BY_ID);

    // then
    assertThat(page.content()).extracting(RoomResponse::id).containsExactly(repair.getId());
  }

  @Test
  @DisplayName("RELEASED-резервация не занимает номер")
  void findAll_releasedReservation_roomIsFree() {
    // given
    Room room = data.room(hotel, "101", 0, true);
    data.reservation(room, 1, day(10), day(13), ReservationStatus.RELEASED);

    // when
    var page =
        roomService.findAll(
            new RoomSearchCriteria(hotel.getId(), null, true, day(10), day(13)), BY_ID);

    // then
    assertThat(page.content()).extracting(RoomResponse::id).containsExactly(room.getId());
  }

  @Test
  @DisplayName(
      "Без дат available=true не показывает номер на ремонте, available=false — только его")
  void findAll_byAvailability_filtersOperationalState() {
    // given
    Room open = data.room(hotel, "101", 0, true);
    Room repair = data.room(hotel, "102", 0, false);

    // when
    var available =
        roomService.findAll(new RoomSearchCriteria(hotel.getId(), null, true, null, null), BY_ID);
    var unavailable =
        roomService.findAll(
            new RoomSearchCriteria(hotel.getId(), null, false, day(1), day(2)), BY_ID);

    // then
    assertThat(available.content()).extracting(RoomResponse::id).containsExactly(open.getId());
    assertThat(unavailable.content()).extracting(RoomResponse::id).containsExactly(repair.getId());
  }

  @Test
  @DisplayName("Сортировка по цене и фильтр minCapacity работают на реальной схеме")
  void findAll_sortedByPriceDesc_withMinCapacity() {
    // given
    Room cheap = data.room(hotel, "101", 0, true);
    Room expensive = data.room(hotel, "102", 0, true);
    expensive.setPricePerNight(new BigDecimal("9000.00"));
    roomRepository.save(expensive);
    Room single = data.room(hotel, "103", 0, true);
    single.setCapacity(1);
    roomRepository.save(single);

    // when
    var page =
        roomService.findAll(
            new RoomSearchCriteria(null, 2, true, null, null),
            PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "pricePerNight")));

    // then
    assertThat(page.content())
        .extracting(RoomResponse::id)
        .containsExactly(expensive.getId(), cheap.getId());
    assertThat(page.totalElements()).isEqualTo(2);
  }

  @Test
  @DisplayName("Рекомендации: times_booked ASC, затем id ASC; занятые и на ремонте исключены")
  void recommend_ordersByTimesBookedThenId() {
    // given
    Room twice = data.room(hotel, "101", 2, true);
    Room onceFirst = data.room(hotel, "102", 1, true);
    Room never = data.room(hotel, "103", 0, true);
    Room onceSecond = data.room(hotel, "104", 1, true);
    data.room(hotel, "105", 0, false);
    Room busy = data.room(hotel, "106", 1, true);
    data.reservation(busy, 7, day(20), day(22), ReservationStatus.ACTIVE);

    // when
    List<RoomResponse> rooms =
        roomService.recommend(
            new RoomSearchCriteria(hotel.getId(), null, true, day(20), day(22)), 10);

    // then
    assertThat(rooms)
        .extracting(RoomResponse::id)
        .containsExactly(never.getId(), onceFirst.getId(), onceSecond.getId(), twice.getId());
  }

  @Test
  @DisplayName("Рекомендации: limit ограничивает список, сохраняя порядок")
  void recommend_limit_truncatesList() {
    // given
    data.room(hotel, "101", 3, true);
    Room least = data.room(hotel, "102", 0, true);
    Room middle = data.room(hotel, "103", 1, true);

    // when
    List<RoomResponse> rooms =
        roomService.recommend(new RoomSearchCriteria(hotel.getId(), null, true, day(1), day(2)), 2);

    // then
    assertThat(rooms).extracting(RoomResponse::id).containsExactly(least.getId(), middle.getId());
  }

  @Test
  @DisplayName("Рекомендации по несуществующему отелю — пустой список, не 404")
  void recommend_unknownHotel_returnsEmptyList() {
    // given
    data.room(hotel, "101", 0, true);

    // when
    List<RoomResponse> rooms =
        roomService.recommend(new RoomSearchCriteria(999_999L, null, true, day(1), day(2)), 10);

    // then
    assertThat(rooms).isEmpty();
  }

  private static LocalDate day(int offset) {
    return TODAY.plusDays(offset);
  }
}
