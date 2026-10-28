package ru.mifi.hotelbooking.hotel.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.mifi.hotelbooking.hotel.dto.ConfirmAvailabilityRequest;
import ru.mifi.hotelbooking.hotel.dto.ReleaseRequest;
import ru.mifi.hotelbooking.hotel.dto.ReservationResponse;
import ru.mifi.hotelbooking.hotel.exception.ErrorDto;
import ru.mifi.hotelbooking.hotel.service.ReservationService;

/** Шаги саги (ADR-003): только сервисный токен Booking; через Gateway путь не существует (404). */
@Tag(name = "Internal", description = "INTERNAL: шаги саги бронирования, только роль SERVICE")
@RestController
@RequestMapping("/api/rooms/{id}")
@RequiredArgsConstructor
public class ReservationController {

  private final ReservationService reservationService;

  @Operation(
      summary = "INTERNAL: подтвердить доступность номера на даты (SERVICE)",
      description =
          "Создаёт ACTIVE-резервацию под блокировкой строки номера; повтор тем же requestId —"
              + " 200 с той же резервацией. Через Gateway недоступен.")
  @ApiResponse(responseCode = "200", description = "Резервация ACTIVE (новая или повтор)")
  @ApiResponse(
      responseCode = "400",
      description = "Ошибка валидации, endDate <= startDate",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "403",
      description = "Нужна роль SERVICE",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "404",
      description = "ROOM_NOT_FOUND",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "409",
      description = "ROOM_ALREADY_BOOKED / ROOM_UNAVAILABLE / RESERVATION_RELEASED",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "503",
      description = "ROOM_BUSY, заголовок Retry-After: 1",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PreAuthorize("hasRole('SERVICE')")
  @PostMapping("/confirm-availability")
  public ReservationResponse confirmAvailability(
      @PathVariable Long id, @Valid @RequestBody ConfirmAvailabilityRequest request) {
    return reservationService.confirmAvailability(id, request);
  }

  @Operation(
      summary = "INTERNAL: снять блокировку номера (SERVICE)",
      description =
          "ACTIVE -> RELEASED; повтор — 200 без изменений; без резервации — «надгробие»,"
              + " поздний confirm получит 409. Через Gateway недоступен.")
  @ApiResponse(responseCode = "200", description = "Резервация RELEASED")
  @ApiResponse(
      responseCode = "400",
      description = "Ошибка валидации",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "403",
      description = "Нужна роль SERVICE",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "404",
      description = "ROOM_NOT_FOUND",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "409",
      description = "ROOM_ALREADY_BOOKED: ключ другой брони",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "503",
      description = "ROOM_BUSY, заголовок Retry-After: 1",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PreAuthorize("hasRole('SERVICE')")
  @PostMapping("/release")
  public ReservationResponse release(
      @PathVariable Long id, @Valid @RequestBody ReleaseRequest request) {
    return reservationService.release(id, request);
  }
}
