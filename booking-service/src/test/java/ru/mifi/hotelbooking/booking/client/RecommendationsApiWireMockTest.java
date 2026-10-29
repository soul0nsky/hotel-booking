package ru.mifi.hotelbooking.booking.client;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import ru.mifi.hotelbooking.booking.support.Breakers;
import ru.mifi.hotelbooking.booking.support.TestJwt;
import ru.mifi.hotelbooking.booking.support.TestSecurityConfig;

/** {@code GET /api/bookings/recommendations} целиком: контроллер → Feign → WireMock (ADR-005). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestSecurityConfig.class)
@ActiveProfiles("test")
class RecommendationsApiWireMockTest {

  private static final String RECOMMEND_PATH = "/api/rooms/recommend";

  @RegisterExtension
  static WireMockExtension hotel =
      WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

  @DynamicPropertySource
  static void hotelUrl(DynamicPropertyRegistry registry) {
    registry.add("spring.cloud.openfeign.client.config.hotel-service.url", hotel::baseUrl);
  }

  @Autowired private CircuitBreakerRegistry circuitBreakerRegistry;
  @Autowired private MockMvc mockMvc;

  @BeforeEach
  void resetBreaker() {
    Breakers.resetClosed(breaker());
  }

  @Test
  @DisplayName("GET /api/bookings/recommendations: USER → 200, параметры к Hotel, порядок Hotel")
  void recommendations_user_returnsHotelListInHotelOrder() throws Exception {
    // given
    hotel.stubFor(
        get(urlPathEqualTo(RECOMMEND_PATH))
            .withQueryParam("startDate", equalTo("2026-11-07"))
            .withQueryParam("endDate", equalTo("2026-11-09"))
            .withQueryParam("minCapacity", equalTo("2"))
            .willReturn(
                okJson(
                    """
                    [{"id":5,"hotelId":1,"number":"105","capacity":2,"pricePerNight":50.00,
                      "available":true,"timesBooked":0},
                     {"id":1,"hotelId":1,"number":"101","capacity":2,"pricePerNight":50.00,
                      "available":true,"timesBooked":2}]""")));

    // when
    var result = mockMvc.perform(recommendations().param("minCapacity", "2").with(TestJwt.user(1)));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value(5))
        .andExpect(jsonPath("$[0].timesBooked").value(0))
        .andExpect(jsonPath("$[1].id").value(1));
  }

  @Test
  @DisplayName(
      "GET /api/bookings/recommendations: 400 от Hotel → 400 VALIDATION_FAILED с fieldErrors")
  void recommendations_hotelValidationFailed_returns400WithFieldErrors() throws Exception {
    // given
    hotel.stubFor(get(urlPathEqualTo(RECOMMEND_PATH)).willReturn(validationFailedJson()));

    // when
    var result = mockMvc.perform(recommendations().param("limit", "0").with(TestJwt.user(1)));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.path").value("/api/bookings/recommendations"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("limit"))
        .andExpect(
            jsonPath("$.fieldErrors[0].message").value("must be greater than or equal to 1"));
    assertThat(hotel.getAllServeEvents()).hasSize(1);
  }

  @Test
  @DisplayName("GET /api/bookings/recommendations: 400 BAD_REQUEST от Hotel → 400 без fieldErrors")
  void recommendations_hotelBadRequest_returns400() throws Exception {
    // given
    hotel.stubFor(get(urlPathEqualTo(RECOMMEND_PATH)).willReturn(errorJson(400, "BAD_REQUEST")));

    // when
    var result = mockMvc.perform(recommendations().with(TestJwt.user(1)));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
        .andExpect(jsonPath("$.fieldErrors").doesNotExist());
  }

  @Test
  @DisplayName("GET /api/bookings/recommendations: Hotel 500 ×3 → 503 HOTEL_UNAVAILABLE")
  void recommendations_hotelFails_returns503() throws Exception {
    // given
    hotel.stubFor(get(urlPathEqualTo(RECOMMEND_PATH)).willReturn(aResponse().withStatus(500)));

    // when
    var result = mockMvc.perform(recommendations().with(TestJwt.user(1)));

    // then
    result
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.error").value("HOTEL_UNAVAILABLE"));
    assertThat(hotel.getAllServeEvents()).hasSize(3);
  }

  @Test
  @DisplayName("GET /api/bookings/recommendations: breaker OPEN → 503, Hotel не вызывается")
  void recommendations_breakerOpen_returns503() throws Exception {
    // given
    breaker().transitionToOpenState();

    // when
    var result = mockMvc.perform(recommendations().with(TestJwt.admin(1)));

    // then
    result
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.error").value("HOTEL_UNAVAILABLE"));
    assertThat(hotel.getAllServeEvents()).isEmpty();
  }

  private static MockHttpServletRequestBuilder recommendations() {
    return MockMvcRequestBuilders.get("/api/bookings/recommendations")
        .param("startDate", "2026-11-07")
        .param("endDate", "2026-11-09");
  }

  private static ResponseDefinitionBuilder validationFailedJson() {
    return aResponse()
        .withStatus(400)
        .withHeader("Content-Type", "application/json")
        .withBody(
            """
            {"timestamp":"2026-10-28T12:00:00Z","status":400,"error":"VALIDATION_FAILED",
             "message":"Validation failed","path":"/api/rooms/recommend",
             "fieldErrors":[{"field":"limit","message":"must be greater than or equal to 1"}]}""");
  }

  private static ResponseDefinitionBuilder errorJson(int status, String code) {
    return aResponse()
        .withStatus(status)
        .withHeader("Content-Type", "application/json")
        .withBody(
            """
            {"timestamp":"2026-10-28T12:00:00Z","status":%d,"error":"%s",
             "message":"Hotel says %s","path":"/api/rooms"}"""
                .formatted(status, code, code));
  }

  private CircuitBreaker breaker() {
    return circuitBreakerRegistry.circuitBreaker(HotelClientAdapterImpl.HOTEL);
  }
}
