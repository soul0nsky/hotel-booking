package ru.mifi.hotelbooking.booking.client;

import feign.FeignException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import ru.mifi.hotelbooking.booking.client.dto.ConfirmAvailabilityRequest;
import ru.mifi.hotelbooking.booking.client.dto.RecommendQuery;
import ru.mifi.hotelbooking.booking.client.dto.ReleaseRequest;
import ru.mifi.hotelbooking.booking.client.dto.ReservationResponse;
import ru.mifi.hotelbooking.booking.client.dto.RoomResponse;

/**
 * Retry снаружи CircuitBreaker (порядок аспектов resilience4j): каждая попытка учитывается
 * breaker-ом, а {@code CallNotPermittedException} Retry не повторяет. Тело метода — одна попытка.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HotelClientAdapterImpl implements HotelClientAdapter {

  static final String HOTEL = "hotel";
  static final String HOTEL_RELEASE = "hotelRelease";

  private final HotelClient hotelClient;
  private final HotelErrorMapper errorMapper;

  @Override
  @Retry(name = HOTEL)
  @CircuitBreaker(name = HOTEL)
  public ReservationResponse confirm(
      long bookingId, long roomId, LocalDate startDate, LocalDate endDate) {
    String requestId = HotelClientAdapter.attemptKey(bookingId, roomId);
    log.info("hotel confirm-availability room={} requestId={}", roomId, requestId);
    var request = new ConfirmAvailabilityRequest(bookingId, requestId, startDate, endDate);
    return call(
        "confirm-availability", false, () -> hotelClient.confirmAvailability(roomId, request));
  }

  @Override
  @Retry(name = HOTEL_RELEASE)
  public ReservationResponse release(long bookingId, long roomId) {
    String requestId = HotelClientAdapter.attemptKey(bookingId, roomId);
    log.info("hotel release room={} requestId={}", roomId, requestId);
    var request = new ReleaseRequest(bookingId, requestId);
    return call("release", false, () -> hotelClient.release(roomId, request));
  }

  @Override
  @Retry(name = HOTEL)
  @CircuitBreaker(name = HOTEL)
  public List<RoomResponse> recommend(RecommendQuery query) {
    log.info("hotel recommend dates={}..{}", query.startDate(), query.endDate());
    return call(
        "recommend",
        true,
        () ->
            hotelClient.recommend(
                query.startDate(),
                query.endDate(),
                query.hotelId(),
                query.minCapacity(),
                query.limit()));
  }

  private <T> T call(String operation, boolean badRequestPassesThrough, Supplier<T> hotelCall) {
    try {
      return hotelCall.get();
    } catch (FeignException ex) {
      throw errorMapper.map(operation, ex, badRequestPassesThrough);
    }
  }
}
