package ru.mifi.hotelbooking.booking.client;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import ru.mifi.hotelbooking.booking.client.dto.RecommendQuery;
import ru.mifi.hotelbooking.booking.client.dto.ReservationResponse;
import ru.mifi.hotelbooking.booking.client.dto.RoomResponse;
import ru.mifi.hotelbooking.booking.exception.ErrorCode;
import ru.mifi.hotelbooking.booking.exception.FieldErrorDto;
import ru.mifi.hotelbooking.booking.exception.HotelClientException;
import ru.mifi.hotelbooking.booking.exception.HotelUnavailableException;
import ru.mifi.hotelbooking.booking.exception.RoomConflictException;
import ru.mifi.hotelbooking.booking.support.Breakers;
import ru.mifi.hotelbooking.booking.support.TestJwt;
import ru.mifi.hotelbooking.booking.support.TestSecurityConfig;

/**
 * Устойчивость вызовов Hotel по ADR-005 на реальном HTTP: Feign → WireMock на динамическом порту,
 * настоящие тайм-ауты, Retry и CircuitBreaker из application.yml.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestSecurityConfig.class)
@ActiveProfiles("test")
class HotelClientAdapterWireMockTest {

  private static final long BOOKING_ID = 42L;
  private static final long ROOM_ID = 7L;
  private static final String CONFIRM_PATH = "/api/rooms/7/confirm-availability";
  private static final String RELEASE_PATH = "/api/rooms/7/release";
  private static final String RECOMMEND_PATH = "/api/rooms/recommend";
  private static final LocalDate START = LocalDate.of(2026, 11, 7);
  private static final LocalDate END = LocalDate.of(2026, 11, 9);

  @RegisterExtension
  static WireMockExtension hotel =
      WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

  @DynamicPropertySource
  static void hotelUrl(DynamicPropertyRegistry registry) {
    registry.add("spring.cloud.openfeign.client.config.hotel-service.url", hotel::baseUrl);
  }

  @Autowired private HotelClientAdapter adapter;
  @Autowired private CircuitBreakerRegistry circuitBreakerRegistry;
  @Autowired private MockMvc mockMvc;

  @BeforeEach
  void resetBreaker() {
    Breakers.resetClosed(breaker());
  }

  @Test
  @DisplayName("confirm: 200 — один вызов, ключ попытки <bookingId>:<roomId>, ответ разобран")
  void confirm_ok_returnsReservation() {
    // given
    hotel.stubFor(post(CONFIRM_PATH).willReturn(okJson(reservationJson("ACTIVE"))));

    // when
    ReservationResponse response = adapter.confirm(BOOKING_ID, ROOM_ID, START, END);

    // then
    assertThat(response.status()).isEqualTo("ACTIVE");
    assertThat(response.requestId()).isEqualTo("42:7");
    hotel.verify(
        1,
        postRequestedFor(urlPathEqualTo(CONFIRM_PATH))
            .withRequestBody(
                equalToJson(
                    """
                    {"bookingId":42,"requestId":"42:7",
                     "startDate":"2026-11-07","endDate":"2026-11-09"}""")));
  }

  @Test
  @DisplayName("confirm: 500 — 3 попытки с растущим интервалом, затем HotelUnavailableException")
  void confirm_serverError_retriesWithBackoffThenUnavailable() {
    // given
    hotel.stubFor(post(CONFIRM_PATH).willReturn(aResponse().withStatus(500)));

    // when
    var thrown = assertThatThrownBy(() -> adapter.confirm(BOOKING_ID, ROOM_ID, START, END));

    // then
    thrown
        .isInstanceOf(HotelUnavailableException.class)
        .extracting("code")
        .isEqualTo(ErrorCode.HOTEL_UNAVAILABLE);
    List<Instant> attempts = attemptTimes(CONFIRM_PATH);
    assertThat(attempts).hasSize(3);
    long firstPause = attempts.get(1).toEpochMilli() - attempts.get(0).toEpochMilli();
    long secondPause = attempts.get(2).toEpochMilli() - attempts.get(1).toEpochMilli();
    assertThat(firstPause).isGreaterThanOrEqualTo(200);
    assertThat(secondPause).isGreaterThanOrEqualTo(400).isGreaterThan(firstPause);
  }

  @Test
  @DisplayName("confirm: 503 ROOM_BUSY — ретраится, второй попыткой проходит")
  void confirm_roomBusyThenOk_retriesAndSucceeds() {
    // given
    hotel.stubFor(
        post(CONFIRM_PATH)
            .inScenario("busy")
            .whenScenarioStateIs("Started")
            .willReturn(errorJson(503, "ROOM_BUSY").withHeader("Retry-After", "1"))
            .willSetStateTo("free"));
    hotel.stubFor(
        post(CONFIRM_PATH)
            .inScenario("busy")
            .whenScenarioStateIs("free")
            .willReturn(okJson(reservationJson("ACTIVE"))));

    // when
    ReservationResponse response = adapter.confirm(BOOKING_ID, ROOM_ID, START, END);

    // then
    assertThat(response.status()).isEqualTo("ACTIVE");
    hotel.verify(2, postRequestedFor(urlPathEqualTo(CONFIRM_PATH)));
  }

  @Test
  @DisplayName("confirm: ответ дольше read-timeout 2 с — тайм-аут, 3 попытки, HotelUnavailable")
  void confirm_slowerThanReadTimeout_timesOutAndRetries() {
    // given
    hotel.stubFor(
        post(CONFIRM_PATH).willReturn(okJson(reservationJson("ACTIVE")).withFixedDelay(3000)));
    long started = System.nanoTime();

    // when
    var thrown = assertThatThrownBy(() -> adapter.confirm(BOOKING_ID, ROOM_ID, START, END));

    // then
    thrown.isInstanceOf(HotelUnavailableException.class);
    long elapsedMillis = (System.nanoTime() - started) / 1_000_000;
    hotel.verify(3, postRequestedFor(urlPathEqualTo(CONFIRM_PATH)));
    // 3 × 2000 мс тайм-аута + паузы 200 и 400 мс; без тайм-аута было бы ≥ 9000 мс
    assertThat(elapsedMillis).isBetween(6_000L, 8_500L);
  }

  @Test
  @DisplayName("confirm: нет соединения с Hotel — HotelUnavailableException после 3 попыток")
  void confirm_connectionRefused_unavailable() {
    // given
    hotel.stubFor(
        post(CONFIRM_PATH).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

    // when
    var thrown = assertThatThrownBy(() -> adapter.confirm(BOOKING_ID, ROOM_ID, START, END));

    // then
    thrown.isInstanceOf(HotelUnavailableException.class);
    hotel.verify(3, postRequestedFor(urlPathEqualTo(CONFIRM_PATH)));
  }

  @Test
  @DisplayName("Серия сбоев открывает breaker; при OPEN вызов падает сразу, Hotel не вызывается")
  void confirm_repeatedFailures_openBreakerAndRejectWithoutCall() {
    // given
    hotel.stubFor(post(CONFIRM_PATH).willReturn(aResponse().withStatus(500)));
    assertThatThrownBy(() -> adapter.confirm(BOOKING_ID, ROOM_ID, START, END))
        .isInstanceOf(HotelUnavailableException.class);
    // 4-я и 5-я попытки добивают окно до minimumNumberOfCalls=5 → OPEN, 6-я уже не выполняется
    assertThatThrownBy(() -> adapter.confirm(BOOKING_ID, ROOM_ID, START, END))
        .isInstanceOf(CallNotPermittedException.class);
    assertThat(breaker().getState()).isEqualTo(CircuitBreaker.State.OPEN);
    hotel.resetRequests();

    // when
    var thrown = assertThatThrownBy(() -> adapter.confirm(BOOKING_ID, ROOM_ID, START, END));

    // then
    thrown.isInstanceOf(CallNotPermittedException.class);
    hotel.verify(0, postRequestedFor(urlPathEqualTo(CONFIRM_PATH)));
  }

  @Test
  @DisplayName("confirm: 409 — одна попытка, RoomConflictException с кодом Hotel")
  void confirm_conflict_noRetryAndHotelCode() {
    // given
    hotel.stubFor(post(CONFIRM_PATH).willReturn(errorJson(409, "ROOM_UNAVAILABLE")));

    // when
    var thrown = assertThatThrownBy(() -> adapter.confirm(BOOKING_ID, ROOM_ID, START, END));

    // then
    thrown
        .isInstanceOf(RoomConflictException.class)
        .extracting("code")
        .isEqualTo(ErrorCode.ROOM_UNAVAILABLE);
    hotel.verify(1, postRequestedFor(urlPathEqualTo(CONFIRM_PATH)));
  }

  @Test
  @DisplayName("10 ответов 409 подряд не открывают breaker и не учитываются в нём")
  void confirm_tenConflicts_breakerStaysClosed() {
    // given
    hotel.stubFor(post(CONFIRM_PATH).willReturn(errorJson(409, "ROOM_ALREADY_BOOKED")));

    // when
    for (int i = 0; i < 10; i++) {
      assertThatThrownBy(() -> adapter.confirm(BOOKING_ID, ROOM_ID, START, END))
          .isInstanceOf(RoomConflictException.class);
    }

    // then
    assertThat(breaker().getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    assertThat(breaker().getMetrics().getNumberOfFailedCalls()).isZero();
    hotel.verify(10, postRequestedFor(urlPathEqualTo(CONFIRM_PATH)));
  }

  @Test
  @DisplayName("confirm: 409 с кодом вне errors.md — конфликт ROOM_ALREADY_BOOKED")
  void confirm_conflictWithUnknownCode_mapsToRoomAlreadyBooked() {
    // given
    hotel.stubFor(post(CONFIRM_PATH).willReturn(errorJson(409, "SOMETHING_NEW")));

    // when
    var thrown = assertThatThrownBy(() -> adapter.confirm(BOOKING_ID, ROOM_ID, START, END));

    // then
    thrown.extracting("code").isEqualTo(ErrorCode.ROOM_ALREADY_BOOKED);
  }

  @Test
  @DisplayName("confirm: 404 ROOM_NOT_FOUND — без ретраев, HotelClientException ROOM_NOT_FOUND")
  void confirm_roomNotFound_noRetry() {
    // given
    hotel.stubFor(post(CONFIRM_PATH).willReturn(errorJson(404, "ROOM_NOT_FOUND")));

    // when
    var thrown = assertThatThrownBy(() -> adapter.confirm(BOOKING_ID, ROOM_ID, START, END));

    // then
    thrown
        .isInstanceOf(HotelClientException.class)
        .extracting("code")
        .isEqualTo(ErrorCode.ROOM_NOT_FOUND);
    hotel.verify(1, postRequestedFor(urlPathEqualTo(CONFIRM_PATH)));
    assertThat(breaker().getMetrics().getNumberOfFailedCalls()).isZero();
  }

  @Test
  @DisplayName("confirm: 401 и 403 от Hotel — ошибка конфигурации: без ретраев, INTERNAL_ERROR")
  void confirm_unauthorizedOrForbidden_noRetryInternalError() {
    // given
    hotel.stubFor(
        post(CONFIRM_PATH)
            .willReturn(errorJson(401, "UNAUTHORIZED").withHeader("WWW-Authenticate", "Bearer")));
    hotel.stubFor(
        post("/api/rooms/8/confirm-availability").willReturn(errorJson(403, "FORBIDDEN")));

    // when
    var unauthorized = assertThatThrownBy(() -> adapter.confirm(BOOKING_ID, ROOM_ID, START, END));
    var forbidden = assertThatThrownBy(() -> adapter.confirm(BOOKING_ID, 8L, START, END));

    // then
    unauthorized
        .isInstanceOf(HotelClientException.class)
        .extracting("code", "hotelStatus")
        .containsExactly(ErrorCode.INTERNAL_ERROR, 401);
    forbidden
        .isInstanceOf(HotelClientException.class)
        .extracting("code", "hotelStatus")
        .containsExactly(ErrorCode.INTERNAL_ERROR, 403);
    hotel.verify(1, postRequestedFor(urlPathEqualTo(CONFIRM_PATH)));
    hotel.verify(1, postRequestedFor(urlPathEqualTo("/api/rooms/8/confirm-availability")));
  }

  @Test
  @DisplayName("release при OPEN breaker hotel проходит: отдельный instance hotelRelease без CB")
  void release_breakerOpen_stillCallsHotel() {
    // given
    breaker().transitionToOpenState();
    hotel.stubFor(post(RELEASE_PATH).willReturn(okJson(reservationJson("RELEASED"))));

    // when
    ReservationResponse response = adapter.release(BOOKING_ID, ROOM_ID);

    // then
    assertThat(response.status()).isEqualTo("RELEASED");
    hotel.verify(
        1,
        postRequestedFor(urlPathEqualTo(RELEASE_PATH))
            .withRequestBody(equalToJson("{\"bookingId\":42,\"requestId\":\"42:7\"}")));
    assertThat(breaker().getState()).isEqualTo(CircuitBreaker.State.OPEN);
  }

  @Test
  @DisplayName("release: 500 — 3 попытки (Retry hotelRelease), затем HotelUnavailableException")
  void release_serverError_retriedThreeTimes() {
    // given
    hotel.stubFor(post(RELEASE_PATH).willReturn(aResponse().withStatus(500)));

    // when
    var thrown = assertThatThrownBy(() -> adapter.release(BOOKING_ID, ROOM_ID));

    // then
    thrown.isInstanceOf(HotelUnavailableException.class);
    hotel.verify(3, postRequestedFor(urlPathEqualTo(RELEASE_PATH)));
  }

  @Test
  @DisplayName("Сервисный токен: sub=booking-service, roles=[SERVICE], без uid, exp-iat=300; кэш")
  void allCalls_carryCachedServiceToken() throws IOException {
    // given
    hotel.stubFor(post(CONFIRM_PATH).willReturn(okJson(reservationJson("ACTIVE"))));
    hotel.stubFor(post(RELEASE_PATH).willReturn(okJson(reservationJson("RELEASED"))));
    hotel.stubFor(get(urlPathEqualTo(RECOMMEND_PATH)).willReturn(okJson("[]")));

    // when
    adapter.confirm(BOOKING_ID, ROOM_ID, START, END);
    adapter.release(BOOKING_ID, ROOM_ID);
    adapter.recommend(new RecommendQuery(START, END, null, null, null));

    // then
    List<String> headers =
        hotel.getAllServeEvents().stream()
            .map(event -> event.getRequest().getHeader("Authorization"))
            .toList();
    assertThat(headers)
        .hasSize(3)
        .allMatch(h -> h.startsWith("Bearer "))
        .containsOnly(headers.get(0));
    Jwt token = decode(headers.get(0).substring("Bearer ".length()));
    assertThat(token.getSubject()).isEqualTo("booking-service");
    assertThat(token.getClaimAsString("iss")).isEqualTo("booking-service");
    assertThat(token.getClaimAsStringList("roles")).containsExactly("SERVICE");
    assertThat(token.hasClaim("uid")).isFalse();
    assertThat(token.getExpiresAt().getEpochSecond() - token.getIssuedAt().getEpochSecond())
        .isEqualTo(300);
  }

  @Test
  @DisplayName("recommend: параметры уходят в query, порядок Hotel сохраняется")
  void recommend_ok_passesParametersAndKeepsOrder() {
    // given
    hotel.stubFor(
        get(urlPathEqualTo(RECOMMEND_PATH))
            .withQueryParam("startDate", equalTo("2026-11-07"))
            .withQueryParam("endDate", equalTo("2026-11-09"))
            .withQueryParam("hotelId", equalTo("3"))
            .withQueryParam("limit", matching("5"))
            .willReturn(
                okJson(
                    """
                    [{"id":9,"hotelId":3,"number":"901","capacity":2,"pricePerNight":100.00,
                      "available":true,"timesBooked":0},
                     {"id":4,"hotelId":3,"number":"401","capacity":2,"pricePerNight":90.00,
                      "available":true,"timesBooked":3}]""")));

    // when
    List<RoomResponse> rooms = adapter.recommend(new RecommendQuery(START, END, 3L, null, 5));

    // then
    assertThat(rooms).extracting(RoomResponse::id).containsExactly(9L, 4L);
  }

  @Test
  @DisplayName("recommend: 400 от Hotel — без ретраев, BAD_REQUEST с сообщением Hotel")
  void recommend_badRequest_passesThrough() {
    // given
    hotel.stubFor(get(urlPathEqualTo(RECOMMEND_PATH)).willReturn(errorJson(400, "BAD_REQUEST")));

    // when
    var thrown =
        assertThatThrownBy(() -> adapter.recommend(new RecommendQuery(END, START, null, null, 1)));

    // then
    thrown
        .isInstanceOf(HotelClientException.class)
        .hasMessage("Hotel says BAD_REQUEST")
        .extracting("code")
        .isEqualTo(ErrorCode.BAD_REQUEST);
    assertThat(hotel.getAllServeEvents()).hasSize(1);
  }

  @Test
  @DisplayName("recommend: 400 VALIDATION_FAILED от Hotel — код и fieldErrors сохраняются (F8)")
  void recommend_validationFailed_keepsCodeAndFieldErrors() {
    // given
    hotel.stubFor(get(urlPathEqualTo(RECOMMEND_PATH)).willReturn(validationFailedJson()));

    // when
    var thrown =
        assertThatThrownBy(() -> adapter.recommend(new RecommendQuery(START, END, null, null, 0)));

    // then
    thrown
        .isInstanceOf(HotelClientException.class)
        .extracting("code", "fieldErrors")
        .containsExactly(
            ErrorCode.VALIDATION_FAILED,
            List.of(new FieldErrorDto("limit", "must be greater than or equal to 1")));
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

  private CircuitBreaker breaker() {
    return circuitBreakerRegistry.circuitBreaker(HotelClientAdapterImpl.HOTEL);
  }

  private static List<Instant> attemptTimes(String path) {
    return hotel.findAll(postRequestedFor(urlPathEqualTo(path))).stream()
        .map(LoggedRequest::getLoggedDate)
        .map(Date::toInstant)
        .sorted()
        .toList();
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

  private static String reservationJson(String status) {
    return """
        {"reservationId":1,"roomId":7,"bookingId":42,"requestId":"42:7",
         "startDate":"2026-11-07","endDate":"2026-11-09","status":"%s"}"""
        .formatted(status);
  }

  /** Подпись проверяется публичным ключом; срок — нет: часы в тесте фиксированы. */
  private static Jwt decode(String token) throws IOException {
    try (InputStream in = new ClassPathResource("keys/public.pem").getInputStream()) {
      NimbusJwtDecoder decoder =
          NimbusJwtDecoder.withPublicKey(RsaKeyConverters.x509().convert(in)).build();
      decoder.setJwtValidator(jwt -> OAuth2TokenValidatorResult.success());
      return decoder.decode(token);
    }
  }
}
