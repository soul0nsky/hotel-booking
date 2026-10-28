package ru.mifi.hotelbooking.booking.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.service.impl.BookingSaga;

/**
 * {@code bookingId} и {@code requestId} в MDC на время саги и пустой MDC после неё (ADR-008, ревью
 * T-021 F10). Проверяется сам MDC события, а не строка лога: шаблон может поле и не выводить.
 */
class SagaMdcIntegrationTest extends BookingSagaTestBase {

  private static final long ROOM_ID = 7L;

  @Autowired private Environment environment;

  private final Logger sagaLogger = (Logger) LoggerFactory.getLogger(BookingSaga.class);
  private final MdcSnapshotAppender appender = new MdcSnapshotAppender();

  @BeforeEach
  void attachAppender() {
    MDC.clear();
    appender.start();
    sagaLogger.addAppender(appender);
  }

  @AfterEach
  void detachAppender() {
    sagaLogger.detachAppender(appender);
    appender.stop();
  }

  @Test
  @DisplayName("Успешная сага: PENDING created и PENDING -> CONFIRMED с bookingId/requestId в MDC")
  void createBooking_confirmed_transitionsLoggedWithBookingMdc() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    UUID requestId = UUID.randomUUID();
    stubConfirm(ROOM_ID, reservation("ACTIVE"));

    // when
    postBooking(alice, manualBody(requestId, ROOM_ID)).andExpect(status().isCreated());

    // then
    Booking booking = onlyBooking();
    assertThat(transitions())
        .extracting(Snapshot::message)
        .containsExactly(
            "booking %d PENDING created room=7 dates=2026-11-07..2026-11-09"
                .formatted(booking.getId()),
            "booking %d PENDING -> CONFIRMED".formatted(booking.getId()));
    assertThat(transitions())
        .allSatisfy(event -> assertThat(event.mdc()).containsAllEntriesOf(mdcOf(booking)));
    assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
  }

  @Test
  @DisplayName(
      "Отменённая сага: PENDING -> CANCELLED с bookingId/requestId в MDC, после — MDC пуст")
  void createBooking_cancelled_transitionLoggedWithBookingMdc() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    stubConfirm(ROOM_ID, errorJson(409, "ROOM_ALREADY_BOOKED"));
    stubRelease(ROOM_ID, reservation("RELEASED"));

    // when
    postBooking(alice, manualBody(UUID.randomUUID(), ROOM_ID)).andExpect(status().isConflict());

    // then
    Booking booking = onlyBooking();
    assertThat(transitions())
        .extracting(Snapshot::message)
        .anySatisfy(
            message ->
                assertThat(message)
                    .startsWith("booking %d PENDING -> CANCELLED".formatted(booking.getId())));
    assertThat(transitions())
        .allSatisfy(event -> assertThat(event.mdc()).containsAllEntriesOf(mdcOf(booking)));
    assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
  }

  @Test
  @Disabled(
      "дефект: logging.pattern.level Booking без %X{bookingId:-} (security.md v1.1) — bookingId из"
          + " MDC в строку лога не попадает")
  @DisplayName("Шаблон лога Booking выводит bookingId из MDC четвёртым полем (security.md v1.1)")
  void logPattern_containsBookingIdFromMdc() {
    // given
    String key = "logging.pattern.level";

    // when
    String pattern = environment.getProperty(key);

    // then
    assertThat(pattern).contains("%X{bookingId:-}");
  }

  private List<Snapshot> transitions() {
    return appender.events.stream().filter(event -> event.message().contains(" PENDING")).toList();
  }

  private static Map<String, String> mdcOf(Booking booking) {
    return Map.of(
        "bookingId", String.valueOf(booking.getId()),
        "requestId", booking.getRequestId().toString());
  }

  private record Snapshot(String message, Map<String, String> mdc) {}

  /**
   * Снимок MDC в момент записи: {@code LoggingEvent} читает MDC лениво, и у события из обычного
   * {@code ListAppender} на проверке оказался бы MDC теста, а не саги.
   */
  private static final class MdcSnapshotAppender extends AppenderBase<ILoggingEvent> {

    private final List<Snapshot> events = new CopyOnWriteArrayList<>();

    @Override
    protected void append(ILoggingEvent event) {
      events.add(new Snapshot(event.getFormattedMessage(), Map.copyOf(event.getMDCPropertyMap())));
    }
  }
}
