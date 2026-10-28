package ru.mifi.hotelbooking.hotel.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import ru.mifi.hotelbooking.hotel.dto.HotelResponse;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;
import ru.mifi.hotelbooking.hotel.service.HotelService;
import ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig;
import ru.mifi.hotelbooking.hotel.support.TestData;

/** Фильтры и сортировки списка отелей на настоящем H2: регистр, кириллица, LIKE-символы. */
@SpringBootTest
@ActiveProfiles("test")
@Import(FixedClockTestConfig.class)
class HotelSearchIntegrationTest {

  @Autowired private HotelService hotelService;
  @Autowired private HotelRepository hotelRepository;
  @Autowired private RoomRepository roomRepository;
  @Autowired private RoomReservationRepository reservationRepository;
  @Autowired private JdbcTemplate jdbcTemplate;

  @BeforeEach
  void setUp() {
    TestData data =
        new TestData(hotelRepository, roomRepository, reservationRepository, jdbcTemplate);
    data.clear();
    data.hotel("Северная звезда", "Москва", Instant.parse("2026-10-03T00:00:00Z"));
    data.hotel("Невский берег", "Санкт-Петербург", Instant.parse("2026-10-01T00:00:00Z"));
    data.hotel("Волжская волна", "Казань", Instant.parse("2026-10-02T00:00:00Z"));
    data.hotel("Скидки 100%_off", "москва", Instant.parse("2026-10-04T00:00:00Z"));
  }

  @Test
  @DisplayName("city — точное совпадение без учёта регистра, кириллица")
  void findAll_cityCaseInsensitive_matchesExactCity() {
    // when
    var page = hotelService.findAll("МОСКВА", null, byId());

    // then
    assertThat(page.content())
        .extracting(HotelResponse::name)
        .containsExactly("Северная звезда", "Скидки 100%_off");
    assertThat(hotelService.findAll("Моск", null, byId()).content()).isEmpty();
  }

  @Test
  @DisplayName("name — подстрока без учёта регистра")
  void findAll_nameSubstring_matchesIgnoringCase() {
    // when
    var page = hotelService.findAll(null, "ВОЛ", byId());

    // then
    assertThat(page.content()).extracting(HotelResponse::name).containsExactly("Волжская волна");
  }

  @Test
  @DisplayName("name с % и _ ищется буквально, а не как шаблон LIKE")
  void findAll_nameWithLikeWildcards_isLiteral() {
    // when
    var percent = hotelService.findAll(null, "%", byId());
    var underscore = hotelService.findAll(null, "_", byId());
    var literal = hotelService.findAll(null, "0%_o", byId());

    // then
    assertThat(percent.content())
        .extracting(HotelResponse::name)
        .containsExactly("Скидки 100%_off");
    assertThat(underscore.content())
        .extracting(HotelResponse::name)
        .containsExactly("Скидки 100%_off");
    assertThat(literal.totalElements()).isEqualTo(1);
  }

  @Test
  @DisplayName("Сортировки name, city, createdAt работают на реальной схеме")
  void findAll_sortByNameCityCreatedAt_ordersRows() {
    // when
    var byName = hotelService.findAll(null, null, sorted(Sort.by("name")));
    var byCityDesc = hotelService.findAll(null, null, sorted(Sort.by(Sort.Direction.DESC, "city")));
    var byCreatedAt = hotelService.findAll(null, null, sorted(Sort.by("createdAt")));

    // then
    assertThat(byName.content())
        .extracting(HotelResponse::name)
        .containsExactly("Волжская волна", "Невский берег", "Северная звезда", "Скидки 100%_off");
    assertThat(byCityDesc.content())
        .extracting(HotelResponse::city)
        .containsExactly("москва", "Санкт-Петербург", "Москва", "Казань");
    assertThat(byCreatedAt.content())
        .extracting(HotelResponse::name)
        .containsExactly("Невский берег", "Волжская волна", "Северная звезда", "Скидки 100%_off");
  }

  private static PageRequest byId() {
    return sorted(Sort.by("id"));
  }

  private static PageRequest sorted(Sort sort) {
    return PageRequest.of(0, 20, sort);
  }
}
