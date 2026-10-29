package ru.mifi.hotelbooking.booking.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;

/**
 * Идемпотентность по {@code UNIQUE(user_id, request_id)} (ADR-004, docs/saga.md
 * §«Идемпотентность»).
 */
class BookingIdempotencyIntegrationTest extends BookingSagaTestBase {

  private static final long ROOM_ID = 7L;

  @Test
  @DisplayName("Повтор requestId → 200 с той же бронью без Location, confirm вызван 1 раз")
  void createBooking_sameRequestIdTwice_returns200WithSameBookingAndSingleConfirm()
      throws Exception {
    // given
    User alice = user("alice", Role.USER);
    UUID requestId = UUID.randomUUID();
    stubConfirm(ROOM_ID, reservation("ACTIVE"));
    MvcResult first =
        postBooking(alice, manualBody(requestId, ROOM_ID))
            .andExpect(status().isCreated())
            .andReturn();

    // when
    var repeat = postBooking(alice, manualBody(requestId, ROOM_ID));

    // then
    repeat
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(idOf(first)))
        .andExpect(jsonPath("$.status").value("CONFIRMED"))
        .andExpect(header().doesNotExist("Location"));
    assertThat(confirmCalls(ROOM_ID)).isEqualTo(1);
    assertThat(bookingRepository.count()).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "Повтор с другим телом, но тем же requestId — 200 с первой бронью: ключ главнее тела")
  void createBooking_sameRequestIdDifferentBody_returnsFirstBooking() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    UUID requestId = UUID.randomUUID();
    stubConfirm(ROOM_ID, reservation("ACTIVE"));
    MvcResult first =
        postBooking(alice, manualBody(requestId, ROOM_ID))
            .andExpect(status().isCreated())
            .andReturn();

    // when
    var repeat = postBooking(alice, manualBody(requestId, 99L));

    // then
    repeat
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(idOf(first)))
        .andExpect(jsonPath("$.roomId").value(ROOM_ID));
    assertThat(confirmCalls(99L)).isZero();
  }

  @RepeatedTest(5)
  @DisplayName(
      "Два параллельных запроса с одним requestId → одна бронь, оба ответа с её id, без 500")
  void createBooking_parallelSameRequestId_singleBookingNo500() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    UUID requestId = UUID.randomUUID();
    stubConfirm(ROOM_ID, reservation("ACTIVE").withFixedDelay(200));
    CountDownLatch start = new CountDownLatch(1);
    Callable<MvcResult> call =
        () -> {
          start.await();
          return postBooking(alice, manualBody(requestId, ROOM_ID)).andReturn();
        };
    ExecutorService executor = Executors.newFixedThreadPool(2);
    List<MvcResult> results = new ArrayList<>();

    // when
    try {
      List<Future<MvcResult>> futures = List.of(executor.submit(call), executor.submit(call));
      start.countDown();
      for (Future<MvcResult> future : futures) {
        results.add(future.get(30, TimeUnit.SECONDS));
      }
    } finally {
      executor.shutdownNow();
    }

    // then
    Booking booking = onlyBooking();
    assertThat(results)
        .extracting(r -> r.getResponse().getStatus())
        .containsExactlyInAnyOrder(201, 200);
    for (MvcResult result : results) {
      assertThat(idOf(result)).isEqualTo(booking.getId());
    }
    assertThat(booking.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    assertThat(confirmCalls(ROOM_ID)).isEqualTo(1);
  }

  @Test
  @DisplayName("Один requestId у разных пользователей → две разные брони, обе CONFIRMED")
  void createBooking_sameRequestIdDifferentUsers_twoBookings() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    User bob = user("bob", Role.USER);
    UUID requestId = UUID.randomUUID();
    stubConfirm(ROOM_ID, reservation("ACTIVE"));

    // when
    MvcResult forAlice =
        postBooking(alice, manualBody(requestId, ROOM_ID))
            .andExpect(status().isCreated())
            .andReturn();
    MvcResult forBob =
        postBooking(bob, manualBody(requestId, ROOM_ID))
            .andExpect(status().isCreated())
            .andReturn();

    // then
    assertThat(idOf(forAlice)).isNotEqualTo(idOf(forBob));
    assertThat(bookingRepository.findAll())
        .extracting(Booking::getUserId, Booking::getStatus)
        .containsExactlyInAnyOrder(
            Tuple.tuple(alice.getId(), BookingStatus.CONFIRMED),
            Tuple.tuple(bob.getId(), BookingStatus.CONFIRMED));
    assertThat(confirmCalls(ROOM_ID)).isEqualTo(2);
  }
}
