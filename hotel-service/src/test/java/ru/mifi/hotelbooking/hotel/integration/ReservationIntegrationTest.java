package ru.mifi.hotelbooking.hotel.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig.NOW;
import static ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig.TODAY;
import static ru.mifi.hotelbooking.hotel.support.Jwts.admin;
import static ru.mifi.hotelbooking.hotel.support.Jwts.service;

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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import ru.mifi.hotelbooking.hotel.dto.ConfirmAvailabilityRequest;
import ru.mifi.hotelbooking.hotel.dto.ReleaseRequest;
import ru.mifi.hotelbooking.hotel.dto.ReservationResponse;
import ru.mifi.hotelbooking.hotel.entity.Hotel;
import ru.mifi.hotelbooking.hotel.entity.ReservationStatus;
import ru.mifi.hotelbooking.hotel.entity.Room;
import ru.mifi.hotelbooking.hotel.entity.RoomReservation;
import ru.mifi.hotelbooking.hotel.exception.DomainException;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;
import ru.mifi.hotelbooking.hotel.service.ReservationService;
import ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig;
import ru.mifi.hotelbooking.hotel.support.TestData;

/**
 * Шаги саги Hotel (docs/saga.md §«Блокировки в Hotel», ADR-004) на настоящей схеме H2 и её
 * блокировках.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FixedClockTestConfig.class)
class ReservationIntegrationTest {

  private static final String OK = "OK";
  private static final long AWAIT_SECONDS = 10;

  @Autowired private ReservationService reservationService;
  @Autowired private HotelRepository hotelRepository;
  @Autowired private RoomRepository roomRepository;
  @Autowired private RoomReservationRepository reservationRepository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private PlatformTransactionManager transactionManager;
  @Autowired private MockMvc mockMvc;

  private final ExecutorService executor = Executors.newFixedThreadPool(10);
  private TestData data;
  private Room room;

  @BeforeEach
  void setUp() {
    data = new TestData(hotelRepository, roomRepository, reservationRepository, jdbcTemplate);
    data.clear();
    Hotel hotel = data.hotel("Тестовый");
    room = data.room(hotel, "101", 0, true);
  }

  @AfterEach
  void tearDown() {
    executor.shutdownNow();
  }

  @Test
  @DisplayName("10 потоков бронируют один номер на пересекающиеся даты: 1 ACTIVE, 9 × 409")
  void confirm_parallelOverlappingBookings_exactlyOneWins() throws Exception {
    // given
    int threads = 10;
    CountDownLatch start = new CountDownLatch(1);
    List<Future<String>> futures = new ArrayList<>();
    for (long bookingId = 1; bookingId <= threads; bookingId++) {
      // у всех общая ночь day(10), концы разные — пересечение, а не одинаковый запрос
      var request = confirmRequest(bookingId, day(10), day(11 + (int) (bookingId % 3)));
      futures.add(executor.submit(startingTogether(start, () -> confirmOutcome(request))));
    }

    // when
    start.countDown();
    List<String> outcomes = collect(futures);

    // then
    assertThat(countBy(outcomes))
        .containsOnly(Map.entry(OK, 1L), Map.entry("ROOM_ALREADY_BOOKED", 9L));
    assertThat(reservationRepository.countByRoomIdAndStatus(room.getId(), ReservationStatus.ACTIVE))
        .isEqualTo(1);
    assertThat(timesBooked()).isEqualTo(1);
  }

  @Test
  @DisplayName("Повтор confirm тем же ключом — 200 с той же резервацией, times_booked +1 один раз")
  void confirm_repeatSameKey_returnsSameReservation() {
    // given
    var request = confirmRequest(1, day(10), day(13));
    ReservationResponse first = reservationService.confirmAvailability(room.getId(), request);

    // when
    ReservationResponse repeat = reservationService.confirmAvailability(room.getId(), request);

    // then
    assertThat(repeat).isEqualTo(first);
    assertThat(repeat.status()).isEqualTo("ACTIVE");
    assertThat(reservationRepository.count()).isEqualTo(1);
    assertThat(timesBooked()).isEqualTo(1);
  }

  @Test
  @DisplayName("Два параллельных confirm с одним ключом — оба 200, резервация одна")
  void confirm_parallelSameKey_bothSucceedWithOneReservation() throws Exception {
    // given
    var request = confirmRequest(1, day(10), day(13));
    CountDownLatch start = new CountDownLatch(1);
    List<Future<String>> futures =
        List.of(
            executor.submit(startingTogether(start, () -> confirmOutcome(request))),
            executor.submit(startingTogether(start, () -> confirmOutcome(request))));

    // when
    start.countDown();
    List<String> outcomes = collect(futures);

    // then
    assertThat(outcomes).containsExactly(OK, OK);
    assertThat(reservationRepository.count()).isEqualTo(1);
    assertThat(timesBooked()).isEqualTo(1);
  }

  @Test
  @DisplayName("Чужой ключ: confirm с тем же requestId от другой брони — 409, ничего не изменилось")
  void confirm_keyOfAnotherBooking_returns409AndChangesNothing() {
    // given
    var own = confirmRequest(1, day(10), day(13));
    reservationService.confirmAvailability(room.getId(), own);
    var foreign = new ConfirmAvailabilityRequest(2L, own.requestId(), day(20), day(22));

    // when
    String outcome = confirmOutcome(foreign);

    // then
    assertThat(outcome).isEqualTo("ROOM_ALREADY_BOOKED");
    RoomReservation reservation =
        reservationRepository.findByRequestId(own.requestId()).orElseThrow();
    assertThat(reservation.getBookingId()).isEqualTo(1L);
    assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.ACTIVE);
    assertThat(reservation.getEndDate()).isEqualTo(day(13));
    assertThat(timesBooked()).isEqualTo(1);
  }

  @Test
  @DisplayName("Release чужой резервации (другой bookingId) — 409, она остаётся ACTIVE")
  void release_keyOfAnotherBooking_returns409AndChangesNothing() {
    // given
    var own = confirmRequest(1, day(10), day(13));
    reservationService.confirmAvailability(room.getId(), own);

    // when
    String outcome = releaseOutcome(new ReleaseRequest(2L, own.requestId()));

    // then
    assertThat(outcome).isEqualTo("ROOM_ALREADY_BOOKED");
    assertThat(reservationRepository.findByRequestId(own.requestId()).orElseThrow().getStatus())
        .isEqualTo(ReservationStatus.ACTIVE);
    assertThat(timesBooked()).isEqualTo(1);
  }

  @Test
  @DisplayName("Release до confirm — «надгробие»; поздний confirm — 409 RESERVATION_RELEASED")
  void release_beforeConfirm_insertsTombstoneAndBlocksLateConfirm() {
    // given
    var confirm = confirmRequest(1, day(10), day(13));
    ReservationResponse tombstone =
        reservationService.release(room.getId(), new ReleaseRequest(1L, confirm.requestId()));

    // when
    String lateConfirm = confirmOutcome(confirm);

    // then
    assertThat(tombstone.status()).isEqualTo("RELEASED");
    assertThat(tombstone.startDate()).isNull();
    assertThat(tombstone.endDate()).isNull();
    assertThat(lateConfirm).isEqualTo("RESERVATION_RELEASED");
    assertThat(reservationRepository.count()).isEqualTo(1);
    assertThat(timesBooked()).isZero();
  }

  @Test
  @DisplayName(
      "Release ACTIVE — RELEASED, released_at из Clock, times_booked −1; повтор — без изменений")
  void release_active_releasesOnceAndRepeatIsNoop() {
    // given
    var confirm = confirmRequest(1, day(10), day(13));
    reservationService.confirmAvailability(room.getId(), confirm);
    var release = new ReleaseRequest(1L, confirm.requestId());

    // when
    ReservationResponse released = reservationService.release(room.getId(), release);
    ReservationResponse repeat = reservationService.release(room.getId(), release);

    // then
    assertThat(released.status()).isEqualTo("RELEASED");
    assertThat(released.startDate()).isEqualTo(day(10));
    assertThat(repeat).isEqualTo(released);
    assertThat(timesBooked()).isZero();
    assertThat(
            reservationRepository
                .findByRequestId(confirm.requestId())
                .orElseThrow()
                .getReleasedAt())
        .isEqualTo(NOW);
  }

  @Test
  @DisplayName("Release ACTIVE при times_booked = 0 (рассинхрон) — счётчик не уходит ниже 0")
  void release_timesBookedZero_doesNotGoNegative() {
    // given
    data.reservation(room, 5, day(10), day(13), ReservationStatus.ACTIVE);

    // when
    reservationService.release(room.getId(), new ReleaseRequest(5L, "5:" + room.getId()));

    // then
    assertThat(timesBooked()).isZero();
  }

  @Test
  @DisplayName("Номер на ремонте (available = false) — 409 ROOM_UNAVAILABLE, резервации нет")
  void confirm_unavailableRoom_returns409() {
    // given
    room.setAvailable(false);
    roomRepository.save(room);

    // when
    String outcome = confirmOutcome(confirmRequest(1, day(10), day(13)));

    // then
    assertThat(outcome).isEqualTo("ROOM_UNAVAILABLE");
    assertThat(reservationRepository.count()).isZero();
    assertThat(timesBooked()).isZero();
  }

  @ParameterizedTest(name = "бронь [+10, +13), запрос [+{0}, +{1}) -> {2}")
  @CsvSource({
    "13, 15, OK", // заезд в день выезда — полуоткрытый интервал
    "8, 10, OK", // выезд в день заезда
    "12, 14, ROOM_ALREADY_BOOKED",
    "9, 11, ROOM_ALREADY_BOOKED",
    "11, 12, ROOM_ALREADY_BOOKED"
  })
  @DisplayName("Пересечение с ACTIVE — полуоткрытое: день выезда свободен")
  void confirm_overlap_isHalfOpen(int startOffset, int endOffset, String expected) {
    // given
    reservationService.confirmAvailability(room.getId(), confirmRequest(1, day(10), day(13)));

    // when
    String outcome = confirmOutcome(confirmRequest(2, day(startOffset), day(endOffset)));

    // then
    assertThat(outcome).isEqualTo(expected);
  }

  @Test
  @DisplayName("RELEASED-резервация не мешает новой брони на те же даты")
  void confirm_afterRelease_sameDatesSucceed() {
    // given
    var first = confirmRequest(1, day(10), day(13));
    reservationService.confirmAvailability(room.getId(), first);
    reservationService.release(room.getId(), new ReleaseRequest(1L, first.requestId()));

    // when
    String outcome = confirmOutcome(confirmRequest(2, day(10), day(13)));

    // then
    assertThat(outcome).isEqualTo(OK);
    assertThat(timesBooked()).isEqualTo(1);
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  @DisplayName("Нет номера: confirm и release — 404 ROOM_NOT_FOUND, исход записан в лог INFO")
  void confirmAndRelease_missingRoom_return404(CapturedOutput output) {
    // when
    String confirm =
        outcome(
            () ->
                reservationService.confirmAvailability(
                    999_999L, new ConfirmAvailabilityRequest(1L, "1:999999", day(1), day(2))));
    String release =
        outcome(() -> reservationService.release(999_999L, new ReleaseRequest(1L, "1:999999")));

    // then
    assertThat(confirm).isEqualTo("ROOM_NOT_FOUND");
    assertThat(release).isEqualTo("ROOM_NOT_FOUND");
    assertThat(output)
        .contains("confirm room 999999 booking 1 request 1:999999: ROOM_NOT_FOUND")
        .contains("release room 999999 booking 1 request 1:999999: ROOM_NOT_FOUND");
  }

  @Test
  @DisplayName(
      "Строку номера держит другая транзакция дольше LOCK_TIMEOUT: confirm — 503 ROOM_BUSY")
  void confirm_roomLockedLongerThanTimeout_returns503() throws Exception {
    // given
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch done = new CountDownLatch(1);
    Future<?> holder = holdRoomLock(locked, done);
    assertThat(locked.await(AWAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

    // when
    var result =
        mockMvc.perform(
            post("/api/rooms/{id}/confirm-availability", room.getId())
                .with(service())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"bookingId":1,"requestId":"1:%d","startDate":"%s","endDate":"%s"}
                    """
                        .formatted(room.getId(), day(10), day(13))));
    done.countDown();
    holder.get(AWAIT_SECONDS, TimeUnit.SECONDS);

    // then
    result
        .andExpect(status().isServiceUnavailable())
        .andExpect(header().string("Retry-After", "1"))
        .andExpect(jsonPath("$.error").value("ROOM_BUSY"))
        .andExpect(jsonPath("$.status").value(503));
    assertThat(reservationRepository.count()).isZero();
  }

  @Test
  @DisplayName("Строку номера держит другая транзакция: release — 503 ROOM_BUSY")
  void release_roomLockedLongerThanTimeout_returns503() throws Exception {
    // given
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch done = new CountDownLatch(1);
    Future<?> holder = holdRoomLock(locked, done);
    assertThat(locked.await(AWAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

    // when
    var result =
        mockMvc.perform(
            post("/api/rooms/{id}/release", room.getId())
                .with(service())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"bookingId\":1,\"requestId\":\"1:%d\"}".formatted(room.getId())));
    done.countDown();
    holder.get(AWAIT_SECONDS, TimeUnit.SECONDS);

    // then
    result
        .andExpect(status().isServiceUnavailable())
        .andExpect(header().string("Retry-After", "1"))
        .andExpect(jsonPath("$.error").value("ROOM_BUSY"));
  }

  @Test
  @DisplayName("Строку номера держит confirm: DELETE номера — 503 ROOM_BUSY, номер на месте")
  void deleteRoom_roomLockedLongerThanTimeout_returns503() throws Exception {
    // given
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch done = new CountDownLatch(1);
    Future<?> holder = holdRoomLock(locked, done);
    assertThat(locked.await(AWAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

    // when
    var result = mockMvc.perform(delete("/api/rooms/{id}", room.getId()).with(admin()));
    done.countDown();
    holder.get(AWAIT_SECONDS, TimeUnit.SECONDS);

    // then
    result
        .andExpect(status().isServiceUnavailable())
        .andExpect(header().string("Retry-After", "1"))
        .andExpect(jsonPath("$.error").value("ROOM_BUSY"));
    assertThat(roomRepository.existsById(room.getId())).isTrue();
  }

  // держит PESSIMISTIC_WRITE строки номера, пока тест не отпустит done
  private Future<?> holdRoomLock(CountDownLatch locked, CountDownLatch done) {
    TransactionTemplate transaction = new TransactionTemplate(transactionManager);
    return executor.submit(
        () ->
            transaction.executeWithoutResult(
                status -> {
                  roomRepository.findLockedById(room.getId()).orElseThrow();
                  locked.countDown();
                  awaitOrFail(done);
                }));
  }

  private static void awaitOrFail(CountDownLatch latch) {
    try {
      if (!latch.await(AWAIT_SECONDS, TimeUnit.SECONDS)) {
        throw new IllegalStateException("latch was not released in time");
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(ex);
    }
  }

  private static <T> Callable<T> startingTogether(CountDownLatch start, Callable<T> task) {
    return () -> {
      awaitOrFail(start);
      return task.call();
    };
  }

  // исход каждой задачи: OK или машинный код доменной ошибки; прочие исключения валят тест
  private static List<String> collect(List<Future<String>> futures) throws Exception {
    List<String> outcomes = new ArrayList<>();
    for (Future<String> future : futures) {
      outcomes.add(future.get(AWAIT_SECONDS, TimeUnit.SECONDS));
    }
    return outcomes;
  }

  private static Map<String, Long> countBy(List<String> outcomes) {
    return outcomes.stream()
        .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
  }

  private String confirmOutcome(ConfirmAvailabilityRequest request) {
    return outcome(() -> reservationService.confirmAvailability(room.getId(), request));
  }

  private String releaseOutcome(ReleaseRequest request) {
    return outcome(() -> reservationService.release(room.getId(), request));
  }

  private static String outcome(Callable<ReservationResponse> call) {
    try {
      call.call();
      return OK;
    } catch (DomainException ex) {
      return ex.getCode().name();
    } catch (Exception ex) {
      throw new IllegalStateException("unexpected failure", ex);
    }
  }

  private ConfirmAvailabilityRequest confirmRequest(
      long bookingId, LocalDate start, LocalDate end) {
    return new ConfirmAvailabilityRequest(bookingId, bookingId + ":" + room.getId(), start, end);
  }

  private int timesBooked() {
    return roomRepository.findById(room.getId()).orElseThrow().getTimesBooked();
  }

  private static LocalDate day(int offset) {
    return TODAY.plusDays(offset);
  }
}
