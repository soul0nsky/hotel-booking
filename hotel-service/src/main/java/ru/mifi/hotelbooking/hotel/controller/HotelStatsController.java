package ru.mifi.hotelbooking.hotel.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.mifi.hotelbooking.hotel.dto.HotelStatsResponse;
import ru.mifi.hotelbooking.hotel.dto.OverallStatsResponse;
import ru.mifi.hotelbooking.hotel.exception.ErrorDto;
import ru.mifi.hotelbooking.hotel.service.StatsService;

@Tag(name = "Stats", description = "Загрузка отелей и номеров (ADMIN)")
@RestController
@RequestMapping("/api/hotels")
@RequiredArgsConstructor
public class HotelStatsController {

  private static final String PERIOD =
      "Период [from, to): по умолчанию to = сегодня, from = to − 30 дней; to > from, не больше"
          + " 366 дней. Считается по ACTIVE-резервациям.";

  private final StatsService statsService;

  @Operation(summary = "Загрузка отеля за период (ADMIN)", description = PERIOD)
  @ApiResponse(responseCode = "200", description = "Статистика отеля")
  @ApiResponse(
      responseCode = "400",
      description = "Неверный период",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "403",
      description = "Нужна роль ADMIN",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "404",
      description = "HOTEL_NOT_FOUND",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PreAuthorize("hasRole('ADMIN')")
  @GetMapping("/{id}/stats")
  public HotelStatsResponse hotelStats(
      @PathVariable Long id,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
    return statsService.hotelStats(id, from, to);
  }

  @Operation(
      summary = "Сводка загрузки по всем отелям, топ и анти-топ номеров (ADMIN)",
      description = PERIOD)
  @ApiResponse(responseCode = "200", description = "Сводная статистика")
  @ApiResponse(
      responseCode = "400",
      description = "Неверный период",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "403",
      description = "Нужна роль ADMIN",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PreAuthorize("hasRole('ADMIN')")
  @GetMapping("/stats")
  public OverallStatsResponse overallStats(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
    return statsService.overallStats(from, to);
  }
}
