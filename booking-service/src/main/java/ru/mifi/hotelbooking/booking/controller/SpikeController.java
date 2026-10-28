package ru.mifi.hotelbooking.booking.controller;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.mifi.hotelbooking.booking.client.HotelClientAdapter;
import ru.mifi.hotelbooking.booking.client.dto.RecommendQuery;
import ru.mifi.hotelbooking.booking.client.dto.RoomResponse;

// SPIKE: удалить в фазе 3
@RestController
@RequiredArgsConstructor
public class SpikeController {

  private final HotelClientAdapter hotelClientAdapter;
  private final Clock clock;

  @GetMapping("/api/bookings/ping")
  public String ping() {
    return "booking-service";
  }

  /** Проверка сквозного traceId: Gateway → Booking → Hotel с сервисным токеном (T-005). */
  @GetMapping("/api/bookings/spike-recommend")
  @PreAuthorize("hasRole('USER')")
  public List<RoomResponse> spikeRecommend() {
    LocalDate tomorrow = LocalDate.now(clock).plusDays(1);
    return hotelClientAdapter.recommend(
        new RecommendQuery(tomorrow, tomorrow.plusDays(1), null, null, null));
  }
}
