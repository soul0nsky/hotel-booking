package ru.mifi.hotelbooking.hotel.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig.TODAY;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import ru.mifi.hotelbooking.hotel.entity.Hotel;
import ru.mifi.hotelbooking.hotel.entity.Room;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;
import ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig;
import ru.mifi.hotelbooking.hotel.support.TestData;
import ru.mifi.hotelbooking.hotel.support.TestJwtKeys;

/**
 * Работа под нагрузкой (рубрика 1, ADR-004 §«Блокировки H2 под нагрузкой»): настоящий HTTP через
 * Tomcat, боевая цепочка безопасности с подписанным сервисным токеном, блокировки строк H2 с {@code
 * LOCK_TIMEOUT}. Проверка — по состоянию БД, не по логам.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(FixedClockTestConfig.class)
@Slf4j
class ReservationLoadIntegrationTest {

  private static final int ROOMS = 5;
  private static final int THREADS = 50;
  private static final int REQUESTS_PER_ROOM = THREADS / ROOMS;

  /** Первые запросы номера делят ночь {@code day(10)}, остальные — на непересекающихся датах. */
  private static final int OVERLAPPING_PER_ROOM = 5;

  private static final long AWAIT_SECONDS = 30;
  private static final Duration RUN_LIMIT = Duration.ofSeconds(30);

  @Autowired private HotelRepository hotelRepository;
  @Autowired private RoomRepository roomRepository;
  @Autowired private RoomReservationRepository reservationRepository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private ObjectMapper objectMapper;

  @LocalServerPort private int port;

  private final ExecutorService executor = Executors.newFixedThreadPool(THREADS);
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  private final List<Room> rooms = new ArrayList<>();

  @DynamicPropertySource
  static void jwtProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.security.oauth2.resourceserver.jwt.public-key-location",
        TestJwtKeys::publicKeyLocation);
  }

  @BeforeEach
  void setUp() {
    TestData data =
        new TestData(hotelRepository, roomRepository, reservationRepository, jdbcTemplate);
    data.clear();
    Hotel hotel = data.hotel("Нагрузочный");
    for (int i = 1; i <= ROOMS; i++) {
      rooms.add(data.room(hotel, "50" + i, 0, true));
    }
  }

  @AfterEach
  void tearDown() {
    executor.shutdownNow();
  }

  @Test
  @DisplayName(
      "50 потоков confirm на 5 номеров: без 500, коды 200/409/503 ROOM_BUSY, без пересечений ACTIVE,"
          + " times_booked = числу ACTIVE")
  void confirm_fiftyParallelRequestsOnFiveRooms_keepsInvariants() throws Exception {
    // given
    String token = TestJwtKeys.token(TestJwtKeys.ISSUER, "SERVICE");
    CountDownLatch ready = new CountDownLatch(THREADS);
    CountDownLatch start = new CountDownLatch(1);
    List<Attempt> attempts = new ArrayList<>();
    List<Future<Outcome>> futures = new ArrayList<>();
    for (int i = 0; i < THREADS; i++) {
      Attempt attempt = attempt(i);
      attempts.add(attempt);
      futures.add(executor.submit(startingTogether(ready, start, () -> confirm(attempt, token))));
    }
    assertThat(ready.await(AWAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

    // when
    long startedAt = System.nanoTime();
    start.countDown();
    List<Outcome> outcomes = collect(futures);
    Duration elapsed = Duration.ofNanos(System.nanoTime() - startedAt);
    log.info("load: {} confirm in {} ms -> {}", THREADS, elapsed.toMillis(), countBy(outcomes));

    // then
    assertThat(elapsed).isLessThan(RUN_LIMIT);
    assertThat(outcomes)
        .allSatisfy(
            outcome ->
                assertThat(outcome.label())
                    .isIn("200", "409 ROOM_ALREADY_BOOKED", "503 ROOM_BUSY"));
    assertThat(countBy(outcomes)).containsKey("200");
    // непересекающиеся запросы не могут получить 409 — только 200 или 503 при занятой строке
    for (int i = 0; i < THREADS; i++) {
      if (!attempts.get(i).overlapping()) {
        assertThat(outcomes.get(i).status()).as("запрос %d", i).isIn(200, 503);
      }
    }
    assertThat(overlappingActivePairs()).isZero();
    assertThat(timesBookedMismatches()).isEmpty();
    long confirmed = outcomes.stream().filter(outcome -> outcome.status() == 200).count();
    assertThat(activeReservations()).isEqualTo(confirmed);
  }

  /**
   * Запрос {@code i} идёт в номер {@code i % 5}. Из десяти запросов номера первые пять делят ночь
   * {@code day(10)} (концы разные — пересечение, а не повтор), остальные пять — свои интервалы
   * через три дня друг от друга.
   */
  private Attempt attempt(int i) {
    Room room = rooms.get(i % ROOMS);
    int k = i / ROOMS;
    long bookingId = i + 1L;
    if (k < OVERLAPPING_PER_ROOM) {
      return new Attempt(room.getId(), bookingId, day(10), day(11 + k % 3), true);
    }
    LocalDate start = day(30 + 3 * (k - OVERLAPPING_PER_ROOM));
    return new Attempt(room.getId(), bookingId, start, start.plusDays(2), false);
  }

  private Outcome confirm(Attempt attempt, String token) throws Exception {
    String body =
        """
        {"bookingId":%d,"requestId":"%d:%d","startDate":"%s","endDate":"%s"}"""
            .formatted(
                attempt.bookingId(),
                attempt.bookingId(),
                attempt.roomId(),
                attempt.start(),
                attempt.end());
    HttpRequest request =
        HttpRequest.newBuilder(
                URI.create(
                    "http://localhost:%d/api/rooms/%d/confirm-availability"
                        .formatted(port, attempt.roomId())))
            .timeout(Duration.ofSeconds(AWAIT_SECONDS))
            .header("Authorization", "Bearer " + token)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
    HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() == 200) {
      return new Outcome(200, null);
    }
    JsonNode error = objectMapper.readTree(response.body());
    return new Outcome(response.statusCode(), error.path("error").asText());
  }

  /** Пары ACTIVE-резерваций одного номера с пересечением полуоткрытых интервалов. */
  private long overlappingActivePairs() {
    Long pairs =
        jdbcTemplate.queryForObject(
            """
            SELECT COUNT(*) FROM room_reservations a
            JOIN room_reservations b ON a.room_id = b.room_id AND a.id < b.id
            WHERE a.status = 'ACTIVE' AND b.status = 'ACTIVE'
              AND a.start_date < b.end_date AND a.end_date > b.start_date
            """,
            Long.class);
    return pairs == null ? -1 : pairs;
  }

  /** Номера, у которых {@code times_booked} не равен числу ACTIVE-резерваций. */
  private List<Map<String, Object>> timesBookedMismatches() {
    return jdbcTemplate.queryForList(
        """
        SELECT r.id, r.times_booked,
               (SELECT COUNT(*) FROM room_reservations rr
                WHERE rr.room_id = r.id AND rr.status = 'ACTIVE') AS active
        FROM rooms r
        WHERE r.times_booked <> (SELECT COUNT(*) FROM room_reservations rr
                                 WHERE rr.room_id = r.id AND rr.status = 'ACTIVE')
        """);
  }

  private long activeReservations() {
    Long count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM room_reservations WHERE status = 'ACTIVE'", Long.class);
    return count == null ? -1 : count;
  }

  private static <T> Callable<T> startingTogether(
      CountDownLatch ready, CountDownLatch start, Callable<T> task) {
    return () -> {
      ready.countDown();
      if (!start.await(AWAIT_SECONDS, TimeUnit.SECONDS)) {
        throw new IllegalStateException("start latch was not released in time");
      }
      return task.call();
    };
  }

  // исход каждой задачи; исключение задачи (обрыв соединения, тайм-аут) валит тест
  private static List<Outcome> collect(List<Future<Outcome>> futures) throws Exception {
    List<Outcome> outcomes = new ArrayList<>();
    for (Future<Outcome> future : futures) {
      outcomes.add(future.get(AWAIT_SECONDS, TimeUnit.SECONDS));
    }
    return outcomes;
  }

  private static Map<String, Long> countBy(List<Outcome> outcomes) {
    return outcomes.stream()
        .map(Outcome::label)
        .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
  }

  private static LocalDate day(int offset) {
    return TODAY.plusDays(offset);
  }

  private record Attempt(
      long roomId, long bookingId, LocalDate start, LocalDate end, boolean overlapping) {}

  private record Outcome(int status, String error) {

    String label() {
      return error == null ? String.valueOf(status) : status + " " + error;
    }
  }
}
