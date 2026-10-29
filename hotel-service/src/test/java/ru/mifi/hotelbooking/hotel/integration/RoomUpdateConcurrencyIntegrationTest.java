package ru.mifi.hotelbooking.hotel.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig.TODAY;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import ru.mifi.hotelbooking.hotel.dto.ConfirmAvailabilityRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomPatchRequest;
import ru.mifi.hotelbooking.hotel.entity.Room;
import ru.mifi.hotelbooking.hotel.mapper.RoomMapper;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;
import ru.mifi.hotelbooking.hotel.service.ReservationService;
import ru.mifi.hotelbooking.hotel.service.RoomService;
import ru.mifi.hotelbooking.hotel.support.FixedClockTestConfig;
import ru.mifi.hotelbooking.hotel.support.TestData;

/**
 * PATCH пишет строку номера целиком: без блокировки он затёр бы {@code +1} параллельного confirm.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(FixedClockTestConfig.class)
class RoomUpdateConcurrencyIntegrationTest {

  private static final long AWAIT_SECONDS = 10;

  @Autowired private RoomService roomService;
  @Autowired private ReservationService reservationService;
  @Autowired private HotelRepository hotelRepository;
  @Autowired private RoomRepository roomRepository;
  @Autowired private RoomReservationRepository reservationRepository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @MockitoSpyBean private RoomMapper roomMapper;

  private final ExecutorService executor = Executors.newSingleThreadExecutor();
  private Room room;

  @BeforeEach
  void setUp() {
    TestData data =
        new TestData(hotelRepository, roomRepository, reservationRepository, jdbcTemplate);
    data.clear();
    room = data.room(data.hotel("Тестовый"), "101", 0, true);
  }

  @AfterEach
  void tearDown() {
    executor.shutdownNow();
  }

  @Test
  @DisplayName(
      "confirm между чтением и записью PATCH не теряет times_booked: счётчик = числу ACTIVE")
  void update_confirmBetweenReadAndWrite_keepsTimesBookedEqualToActive() {
    // given
    var confirm =
        new ConfirmAvailabilityRequest(
            1L, "1:" + room.getId(), TODAY.plusDays(10), TODAY.plusDays(12));
    AtomicReference<RuntimeException> confirmFailure = new AtomicReference<>();
    doAnswer(
            invocation -> {
              // номер уже прочитан PATCH-ем: confirm из другого потока завершается раньше записи
              executor
                  .submit(() -> confirm(confirm, confirmFailure))
                  .get(AWAIT_SECONDS, TimeUnit.SECONDS);
              return invocation.callRealMethod();
            })
        .when(roomMapper)
        .update(any(), any());

    // when
    roomService.update(room.getId(), new RoomPatchRequest(null, 3, null, null));

    // then
    Room updated = roomRepository.findById(room.getId()).orElseThrow();
    assertThat(updated.getCapacity()).isEqualTo(3);
    assertThat(updated.getTimesBooked()).isEqualTo(activeReservations());
    // confirm либо прошёл, либо не дождался строки номера, которую держит PATCH; другой отказ —
    // ошибка
    assertThat(confirmFailure.get())
        .satisfiesAnyOf(
            failure -> assertThat(failure).isNull(),
            failure -> assertThat(failure).isInstanceOf(PessimisticLockingFailureException.class));
  }

  private void confirm(
      ConfirmAvailabilityRequest request, AtomicReference<RuntimeException> failure) {
    try {
      reservationService.confirmAvailability(room.getId(), request);
    } catch (RuntimeException ex) {
      failure.set(ex);
    }
  }

  private int activeReservations() {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM room_reservations WHERE status = 'ACTIVE'", Integer.class);
    return count == null ? -1 : count;
  }
}
