package ru.mifi.hotelbooking.booking.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.support.TestJwt;

/**
 * Трассировка Booking → Hotel через Feign (ADR-008, ревью T-005 F6). {@code feign-micrometer} в
 * {@code spring-cloud-openfeign-core} — optional: без явной зависимости Feign молча перестаёт
 * передавать {@code traceparent}, и цепочка Gateway → Booking → Hotel рвётся. Тесты по умолчанию
 * трассировку выключают — {@code @AutoConfigureObservability} её возвращает.
 */
@AutoConfigureObservability(metrics = false)
class FeignTracePropagationIntegrationTest extends BookingSagaTestBase {

  private static final long ROOM_ID = 7L;
  private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final String PARENT_SPAN_ID = "00f067aa0ba902b7";

  @Test
  @DisplayName(
      "Входящий traceparent → confirm в Hotel несёт тот же traceId и новый spanId (span Feign)")
  void createBooking_incomingTraceparent_propagatedToHotelWithSameTraceId() throws Exception {
    // given
    User alice = user("alice", Role.USER);
    stubConfirm(ROOM_ID, reservation("ACTIVE"));

    // when
    mockMvc
        .perform(
            MockMvcRequestBuilders.post("/api/bookings")
                .with(TestJwt.user(alice.getId()))
                .header("traceparent", "00-" + TRACE_ID + "-" + PARENT_SPAN_ID + "-01")
                .contentType(MediaType.APPLICATION_JSON)
                .content(manualBody(UUID.randomUUID(), ROOM_ID)))
        .andExpect(status().isCreated());

    // then
    List<LoggedRequest> confirms =
        HOTEL.findAll(postRequestedFor(urlPathEqualTo(confirmPath(ROOM_ID))));
    assertThat(confirms).hasSize(1);
    String traceparent = confirms.get(0).getHeader("traceparent");
    assertThat(traceparent).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01");
    String[] parts = traceparent.split("-");
    assertThat(parts[1]).isEqualTo(TRACE_ID);
    assertThat(parts[2]).isNotEqualTo(PARENT_SPAN_ID);
  }
}
