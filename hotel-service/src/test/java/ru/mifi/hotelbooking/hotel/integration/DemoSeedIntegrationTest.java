package ru.mifi.hotelbooking.hotel.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import ru.mifi.hotelbooking.hotel.dto.HotelRequest;
import ru.mifi.hotelbooking.hotel.dto.HotelStatsResponse;
import ru.mifi.hotelbooking.hotel.dto.RoomRef;
import ru.mifi.hotelbooking.hotel.dto.RoomResponse;
import ru.mifi.hotelbooking.hotel.dto.RoomSearchCriteria;
import ru.mifi.hotelbooking.hotel.dto.RoomStats;
import ru.mifi.hotelbooking.hotel.service.HotelService;
import ru.mifi.hotelbooking.hotel.service.RoomService;
import ru.mifi.hotelbooking.hotel.service.StatsService;

/**
 * Единственный тест на профиле demo (ADR-009): сиды (docs/database.md §«Демо-данные») грузятся и
 * согласованы. Сиды считают даты от CURRENT_DATE базы, поэтому здесь системные часы, а не
 * фиксированный Clock, а день отсчёта тесты берут из самих сидов.
 */
@SpringBootTest(
    properties = {
      "eureka.client.enabled=false",
      "spring.datasource.url=jdbc:h2:mem:hotel-demo-test;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=1000"
    })
@ActiveProfiles("demo")
@DirtiesContext
class DemoSeedIntegrationTest {

  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private RoomService roomService;
  @Autowired private HotelService hotelService;
  @Autowired private StatsService statsService;

  @Test
  @DisplayName("Сиды загружены: 3 отеля, 12 номеров, 9 резерваций (8 ACTIVE)")
  void demoProfile_loadsSeeds() {
    // when
    Integer hotels = count("SELECT COUNT(*) FROM hotels");
    Integer rooms = count("SELECT COUNT(*) FROM rooms");
    Integer reservations = count("SELECT COUNT(*) FROM room_reservations");
    Integer active = count("SELECT COUNT(*) FROM room_reservations WHERE status = 'ACTIVE'");

    // then
    assertThat(hotels).isEqualTo(3);
    assertThat(rooms).isEqualTo(12);
    assertThat(reservations).isEqualTo(9);
    assertThat(active).isEqualTo(8);
  }

  @Test
  @DisplayName("Инвариант ADR-007: times_booked каждого номера = числу его ACTIVE-резерваций")
  void demoProfile_timesBookedMatchesActiveReservations() {
    // when
    List<Map<String, Object>> mismatches =
        jdbcTemplate.queryForList(
            """
            SELECT r.id, r.times_booked,
                   (SELECT COUNT(*) FROM room_reservations rr
                    WHERE rr.room_id = r.id AND rr.status = 'ACTIVE') AS active_count
            FROM rooms r
            WHERE r.times_booked <> (SELECT COUNT(*) FROM room_reservations rr
                                     WHERE rr.room_id = r.id AND rr.status = 'ACTIVE')
            """);

    // then
    assertThat(mismatches).isEmpty();
    assertThat(count("SELECT times_booked FROM rooms WHERE id = 5")).isEqualTo(3);
  }

  @Test
  @DisplayName("Демо-данные: рекомендации отеля 1 на +20..+22 — 103, 102, 101; 104 исключён")
  void demoProfile_recommendScenario() {
    // given
    LocalDate seedDay = seedDay();

    // when
    List<RoomResponse> rooms =
        roomService.recommend(
            new RoomSearchCriteria(1L, null, true, seedDay.plusDays(20), seedDay.plusDays(22)), 10);

    // then
    assertThat(rooms).extracting(RoomResponse::number).containsExactly("103", "102", "101");
  }

  @Test
  @DisplayName("Демо-данные: статистика отеля 2 за 30 дней — 201 загружен, 202–204 простаивают")
  void demoProfile_hotelStatsScenario() {
    // given
    LocalDate seedDay = seedDay();

    // when
    HotelStatsResponse stats = statsService.hotelStats(2L, seedDay.minusDays(30), seedDay);

    // then
    assertThat(stats.rooms())
        .filteredOn(room -> room.number().equals("201"))
        .extracting(RoomStats::occupiedNights)
        .containsExactly(5L);
    assertThat(stats.occupiedRoomNights()).isEqualTo(5);
    assertThat(stats.idleRooms()).extracting(RoomRef::number).containsExactly("202", "203", "204");
  }

  @Test
  @Transactional // откат: вставка не должна влиять на подсчёт сидов в соседних тестах
  @DisplayName("Identity сдвинут на 100: новая запись не падает на дубликате ключа")
  void demoProfile_identityRestartedAfterSeeds() {
    // when
    var created = hotelService.create(new HotelRequest("Новый", "ул. Новая, 1", "Казань"));

    // then
    assertThat(created.id()).isGreaterThanOrEqualTo(100L);
  }

  // День загрузки сидов восстановлен из них самих (резервация 7 начинается через 20 дней):
  // полночь между стартом контекста и тестом не сдвигает даты.
  private LocalDate seedDay() {
    return jdbcTemplate.queryForObject(
        "SELECT DATEADD('DAY', -20, start_date) FROM room_reservations WHERE id = 7",
        LocalDate.class);
  }

  private Integer count(String sql) {
    return jdbcTemplate.queryForObject(sql, Integer.class);
  }
}
