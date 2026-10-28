package ru.mifi.hotelbooking.booking.client;

import java.time.LocalDate;
import java.util.List;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import ru.mifi.hotelbooking.booking.client.dto.ConfirmAvailabilityRequest;
import ru.mifi.hotelbooking.booking.client.dto.ReleaseRequest;
import ru.mifi.hotelbooking.booking.client.dto.ReservationResponse;
import ru.mifi.hotelbooking.booking.client.dto.RoomResponse;
import ru.mifi.hotelbooking.booking.config.HotelFeignConfig;

/**
 * HTTP-контракт Hotel (api-hotel.md). Адрес — из Eureka по имени сервиса; тайм-ауты — {@code
 * spring.cloud.openfeign.client.config.hotel-service}. Напрямую не используется: устойчивость и
 * перевод ответов в доменные исключения — в {@link HotelClientAdapter}.
 */
@FeignClient(name = "hotel-service", configuration = HotelFeignConfig.class)
public interface HotelClient {

  @PostMapping("/api/rooms/{id}/confirm-availability")
  ReservationResponse confirmAvailability(
      @PathVariable("id") long roomId, @RequestBody ConfirmAvailabilityRequest request);

  @PostMapping("/api/rooms/{id}/release")
  ReservationResponse release(@PathVariable("id") long roomId, @RequestBody ReleaseRequest request);

  @GetMapping("/api/rooms/recommend")
  List<RoomResponse> recommend(
      @RequestParam("startDate") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
      @RequestParam("endDate") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
      @RequestParam(value = "hotelId", required = false) Long hotelId,
      @RequestParam(value = "minCapacity", required = false) Integer minCapacity,
      @RequestParam(value = "limit", required = false) Integer limit);
}
