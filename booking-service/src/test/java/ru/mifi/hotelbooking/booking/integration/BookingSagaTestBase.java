package ru.mifi.hotelbooking.booking.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.extension.Parameters;
import com.github.tomakehurst.wiremock.extension.ServeEventListener;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.repository.BookingRepository;
import ru.mifi.hotelbooking.booking.repository.UserRepository;
import ru.mifi.hotelbooking.booking.service.impl.BookingReaper;
import ru.mifi.hotelbooking.booking.support.Breakers;
import ru.mifi.hotelbooking.booking.support.MutableClock;
import ru.mifi.hotelbooking.booking.support.MutableClockConfig;
import ru.mifi.hotelbooking.booking.support.TestJwt;

/**
 * Сага на реальном HTTP: MockMvc → Booking → Feign (Retry, CircuitBreaker, тайм-ауты из
 * application.yml) → WireMock вместо Hotel → H2. Один WireMock на все наследники: адрес Hotel
 * попадает в Spring-контекст, и одинаковая конфигурация даёт один кэшированный контекст.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(MutableClockConfig.class)
@ActiveProfiles("test")
abstract class BookingSagaTestBase {

  static final LocalDate START = LocalDate.parse("2026-11-07");
  static final LocalDate END = LocalDate.parse("2026-11-09");
  static final String RECOMMEND_PATH = "/api/rooms/recommend";

  /** Вызывается в потоке WireMock, когда запрос к Hotel сопоставлен со стабом, до ответа. */
  static final AtomicReference<Consumer<ServeEvent>> ON_HOTEL_REQUEST =
      new AtomicReference<>(event -> {});

  static final WireMockServer HOTEL =
      new WireMockServer(wireMockConfig().dynamicPort().extensions(new HotelRequestProbe()));

  static {
    HOTEL.start();
  }

  @DynamicPropertySource
  static void hotelUrl(DynamicPropertyRegistry registry) {
    registry.add("spring.cloud.openfeign.client.config.hotel-service.url", HOTEL::baseUrl);
  }

  @Autowired MockMvc mockMvc;
  @Autowired ObjectMapper objectMapper;
  @Autowired BookingRepository bookingRepository;
  @Autowired UserRepository userRepository;
  @Autowired CircuitBreakerRegistry circuitBreakerRegistry;
  @Autowired MutableClock clock;
  @Autowired BookingReaper reaper;

  @BeforeEach
  void resetHotelAndClock() {
    HOTEL.resetAll();
    ON_HOTEL_REQUEST.set(event -> {});
    Breakers.resetClosed(breaker());
    clock.reset();
  }

  @AfterEach
  void cleanUp() {
    bookingRepository.deleteAll();
    userRepository.deleteAll();
  }

  CircuitBreaker breaker() {
    return circuitBreakerRegistry.circuitBreaker("hotel");
  }

  User user(String username, Role role) {
    User user = new User();
    user.setUsername(username);
    user.setPassword("$2a$10$hash");
    user.setRole(role);
    return userRepository.save(user);
  }

  ResultActions postBooking(User user, String body) throws Exception {
    return mockMvc.perform(
        MockMvcRequestBuilders.post("/api/bookings")
            .with(TestJwt.user(user.getId()))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  static String manualBody(UUID requestId, long roomId) {
    return """
        {"requestId":"%s","roomId":%d,"startDate":"%s","endDate":"%s"}"""
        .formatted(requestId, roomId, START, END);
  }

  static String autoSelectBody(UUID requestId) {
    return """
        {"requestId":"%s","autoSelect":true,"hotelId":1,"startDate":"%s","endDate":"%s"}"""
        .formatted(requestId, START, END);
  }

  static String confirmPath(long roomId) {
    return "/api/rooms/" + roomId + "/confirm-availability";
  }

  static String releasePath(long roomId) {
    return "/api/rooms/" + roomId + "/release";
  }

  static void stubConfirm(long roomId, ResponseDefinitionBuilder response) {
    HOTEL.stubFor(post(confirmPath(roomId)).willReturn(response));
  }

  static void stubRelease(long roomId, ResponseDefinitionBuilder response) {
    HOTEL.stubFor(post(releasePath(roomId)).willReturn(response));
  }

  static int confirmCalls(long roomId) {
    return HOTEL.findAll(postRequestedFor(urlPathEqualTo(confirmPath(roomId)))).size();
  }

  static int releaseCalls(long roomId) {
    return HOTEL.findAll(postRequestedFor(urlPathEqualTo(releasePath(roomId)))).size();
  }

  static ResponseDefinitionBuilder reservation(String status) {
    return okJson(
        """
        {"reservationId":1,"roomId":7,"bookingId":1,"requestId":"1:7",
         "startDate":"2026-11-07","endDate":"2026-11-09","status":"%s"}"""
            .formatted(status));
  }

  static ResponseDefinitionBuilder errorJson(int status, String code) {
    return aResponse()
        .withStatus(status)
        .withHeader("Content-Type", "application/json")
        .withBody(
            """
            {"timestamp":"2026-10-28T12:00:00Z","status":%d,"error":"%s",
             "message":"Hotel says %s","path":"/api/rooms"}"""
                .formatted(status, code, code));
  }

  static ResponseDefinitionBuilder rooms(long... ids) {
    StringBuilder json = new StringBuilder("[");
    for (int i = 0; i < ids.length; i++) {
      json.append(i == 0 ? "" : ",")
          .append(
              """
              {"id":%d,"hotelId":1,"number":"%d","capacity":2,"pricePerNight":100.00,
               "available":true,"timesBooked":%d}"""
                  .formatted(ids[i], ids[i], i));
    }
    return okJson(json.append("]").toString());
  }

  Booking onlyBooking() {
    List<Booking> bookings = bookingRepository.findAll();
    assertThat(bookings).hasSize(1);
    return bookings.get(0);
  }

  long idOf(MvcResult result) throws Exception {
    JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
    return body.path("id").asLong();
  }

  /** Даёт тесту увидеть запрос к Hotel в момент его получения — до ответа Booking-у. */
  static class HotelRequestProbe implements ServeEventListener {

    @Override
    public String getName() {
      return "hotel-request-probe";
    }

    @Override
    public void afterMatch(ServeEvent serveEvent, Parameters parameters) {
      ON_HOTEL_REQUEST.get().accept(serveEvent);
    }

    @Override
    public boolean applyGlobally() {
      return true;
    }
  }
}
