package ru.mifi.hotelbooking.hotel.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig.TODAY;
import static ru.mifi.hotelbooking.hotel.support.Jwts.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.IntSummaryStatistics;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import ru.mifi.hotelbooking.hotel.entity.Hotel;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;
import ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig;
import ru.mifi.hotelbooking.hotel.support.TestData;

/**
 * Равномерное распределение (рубрика 1, ADR-007): автоподбор берёт первый номер рекомендаций, а
 * рекомендации упорядочены {@code times_booked ASC, id ASC} — нагрузка «перетекает» на наименее
 * загруженные номера.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FixedClockTestConfig.class)
class RecommendEvennessIntegrationTest {

  private static final int ROOMS = 4;
  private static final int BOOKINGS = 20;

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private HotelRepository hotelRepository;
  @Autowired private RoomRepository roomRepository;
  @Autowired private RoomReservationRepository reservationRepository;
  @Autowired private JdbcTemplate jdbcTemplate;

  private Hotel hotel;
  private final List<Long> roomIds = new ArrayList<>();

  @BeforeEach
  void setUp() {
    TestData data =
        new TestData(hotelRepository, roomRepository, reservationRepository, jdbcTemplate);
    data.clear();
    hotel = data.hotel("Равномерный");
    for (int i = 1; i <= ROOMS; i++) {
      roomIds.add(data.room(hotel, "40" + i, 0, true).getId());
    }
    // номер другого отеля с наименьшим счётчиком — фильтр hotelId не должен его предлагать
    data.room(data.hotel("Чужой"), "1", 0, true);
  }

  @Test
  @DisplayName(
      "20 броней «recommend → confirm первого» на 4 номера: разброс times_booked ≤ 1,"
          + " при равенстве — по возрастанию id")
  void recommendThenConfirmFirst_twentyBookings_spreadEvenly() throws Exception {
    // given
    List<Long> chosen = new ArrayList<>();

    // when
    for (int i = 0; i < BOOKINGS; i++) {
      LocalDate start = TODAY.plusDays(10 + 2L * i);
      LocalDate end = start.plusDays(2);
      long roomId = firstRecommended(start, end);
      confirm(roomId, i + 1L, start, end);
      chosen.add(roomId);
    }

    // then
    IntSummaryStatistics timesBooked =
        roomIds.stream()
            .mapToInt(id -> roomRepository.findById(id).orElseThrow().getTimesBooked())
            .summaryStatistics();
    assertThat(timesBooked.getMax() - timesBooked.getMin()).isLessThanOrEqualTo(1);
    assertThat(timesBooked.getSum()).isEqualTo(BOOKINGS);
    // все счётчики равны после каждого круга → следующий круг снова по возрастанию id
    List<Long> expected = new ArrayList<>();
    for (int i = 0; i < BOOKINGS; i++) {
      expected.add(roomIds.get(i % ROOMS));
    }
    assertThat(chosen).containsExactlyElementsOf(expected);
  }

  private long firstRecommended(LocalDate start, LocalDate end) throws Exception {
    String body =
        mockMvc
            .perform(
                get("/api/rooms/recommend")
                    .with(service())
                    .param("hotelId", hotel.getId().toString())
                    .param("startDate", start.toString())
                    .param("endDate", end.toString()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    JsonNode rooms = objectMapper.readTree(body);
    assertThat(rooms).hasSize(ROOMS);
    return rooms.get(0).path("id").asLong();
  }

  private void confirm(long roomId, long bookingId, LocalDate start, LocalDate end)
      throws Exception {
    mockMvc
        .perform(
            post("/api/rooms/{id}/confirm-availability", roomId)
                .with(service())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"bookingId":%d,"requestId":"%d:%d","startDate":"%s","endDate":"%s"}"""
                        .formatted(bookingId, bookingId, roomId, start, end)))
        .andExpect(status().isOk());
  }
}
