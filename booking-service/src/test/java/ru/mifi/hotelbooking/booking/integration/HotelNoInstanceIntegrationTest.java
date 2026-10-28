package ru.mifi.hotelbooking.booking.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.cloud.client.discovery.composite.CompositeDiscoveryClient;
import org.springframework.cloud.client.discovery.simple.SimpleDiscoveryClient;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.repository.BookingRepository;
import ru.mifi.hotelbooking.booking.repository.UserRepository;
import ru.mifi.hotelbooking.booking.support.MutableClockConfig;
import ru.mifi.hotelbooking.booking.support.TestJwt;

/**
 * «Нет инстанса Hotel» (ревью T-005 F5, api-booking.md: «нет инстанса» — строка 5xx таблицы). Здесь
 * у Feign-клиента нет {@code url}: адрес ищет Spring Cloud LoadBalancer, а discovery без Eureka —
 * {@link SimpleDiscoveryClient} без единого инстанса. LoadBalancer отвечает Feign-у 503, адаптер
 * переводит его в {@code HotelUnavailableException} — тот же путь, что у упавшего Hotel.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(MutableClockConfig.class)
@ActiveProfiles("test")
class HotelNoInstanceIntegrationTest {

  private static final String HOTEL_SERVICE = "hotel-service";

  @Autowired private MockMvc mockMvc;
  @Autowired private DiscoveryClient discoveryClient;
  @Autowired private RetryRegistry retryRegistry;
  @Autowired private BookingRepository bookingRepository;
  @Autowired private UserRepository userRepository;

  private User alice;

  @BeforeEach
  void setUp() {
    User user = new User();
    user.setUsername("alice");
    user.setPassword("$2a$10$hash");
    user.setRole(Role.USER);
    alice = userRepository.save(user);
  }

  @AfterEach
  void cleanUp() {
    bookingRepository.deleteAll();
    userRepository.deleteAll();
  }

  @Test
  @DisplayName(
      "Нет инстанса hotel-service в discovery: ретраи → 503 HOTEL_UNAVAILABLE, бронь CANCELLED")
  void createBooking_noHotelInstance_retriedThenCancelledWith503() throws Exception {
    // given
    assertThat(((CompositeDiscoveryClient) discoveryClient).getDiscoveryClients())
        .hasAtLeastOneElementOfType(SimpleDiscoveryClient.class);
    assertThat(discoveryClient.getInstances(HOTEL_SERVICE)).isEmpty();
    Retry.Metrics confirmRetry = retryRegistry.retry("hotel").getMetrics();
    long failedAfterRetryBefore = confirmRetry.getNumberOfFailedCallsWithRetryAttempt();

    // when
    var result =
        mockMvc.perform(
            MockMvcRequestBuilders.post("/api/bookings")
                .with(TestJwt.user(alice.getId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"requestId":"%s","roomId":7,"startDate":"2026-11-07","endDate":"2026-11-09"}"""
                        .formatted(UUID.randomUUID())));

    // then
    result
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.error").value("HOTEL_UNAVAILABLE"));
    assertThat(confirmRetry.getNumberOfFailedCallsWithRetryAttempt())
        .isEqualTo(failedAfterRetryBefore + 1);
    List<Booking> bookings = bookingRepository.findAll();
    assertThat(bookings).hasSize(1);
    Booking booking = bookings.get(0);
    assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    // release тоже не до кого донести: блокировку (если была) добирает reaper
    assertThat(booking.isHotelReleased()).isFalse();
  }
}
