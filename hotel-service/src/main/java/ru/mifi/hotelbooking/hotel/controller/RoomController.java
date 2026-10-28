package ru.mifi.hotelbooking.hotel.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import ru.mifi.hotelbooking.hotel.dto.PageResponse;
import ru.mifi.hotelbooking.hotel.dto.RoomPatchRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomResponse;
import ru.mifi.hotelbooking.hotel.dto.RoomSearchCriteria;
import ru.mifi.hotelbooking.hotel.exception.ErrorDto;
import ru.mifi.hotelbooking.hotel.service.RoomService;

@Tag(name = "Rooms", description = "Номера, поиск свободных и рекомендации")
@RestController
@RequestMapping("/api/rooms")
@RequiredArgsConstructor
public class RoomController {

  private final RoomService roomService;

  @Operation(summary = "Создать номер (ADMIN)")
  @ApiResponse(responseCode = "201", description = "Номер создан, Location — его адрес")
  @ApiResponse(
      responseCode = "400",
      description = "Ошибка валидации",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "403",
      description = "Нужна роль ADMIN",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "404",
      description = "HOTEL_NOT_FOUND",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "409",
      description = "ROOM_NUMBER_TAKEN",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PreAuthorize("hasRole('ADMIN')")
  @PostMapping
  public ResponseEntity<RoomResponse> create(@Valid @RequestBody RoomRequest request) {
    RoomResponse created = roomService.create(request);
    URI location =
        ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{id}")
            .buildAndExpand(created.id())
            .toUri();
    return ResponseEntity.created(location).body(created);
  }

  @Operation(
      summary = "Свободные номера",
      description =
          "С датами — без ACTIVE-резервации на [startDate, endDate); available=false — только"
              + " ADMIN, даты игнорируются; sort ∈ id, number, pricePerNight, capacity,"
              + " timesBooked")
  @ApiResponse(responseCode = "200", description = "Страница номеров")
  @ApiResponse(
      responseCode = "400",
      description = "Неверные даты, параметр или поле сортировки",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "403",
      description = "available=false запрошен не ADMIN",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  // выведенные из эксплуатации номера (available=false) видит только ADMIN
  @PreAuthorize("hasRole('ADMIN') or (hasRole('USER') and #available)")
  @GetMapping
  public PageResponse<RoomResponse> findAll(
      @RequestParam(required = false) Long hotelId,
      @RequestParam(required = false) Integer minCapacity,
      @RequestParam(defaultValue = "true") boolean available,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate startDate,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate endDate,
      @ParameterObject @PageableDefault(size = 20, sort = "id") Pageable pageable) {
    return roomService.findAll(
        new RoomSearchCriteria(hotelId, minCapacity, available, startDate, endDate), pageable);
  }

  @Operation(
      summary = "Рекомендованные номера",
      description =
          "Свободные на [startDate, endDate) номера в порядке times_booked ASC, id ASC;"
              + " несуществующий hotelId — пустой список")
  @ApiResponse(responseCode = "200", description = "Список номеров")
  @ApiResponse(
      responseCode = "400",
      description = "Нет дат, endDate <= startDate или limit вне 1..50",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PreAuthorize("hasAnyRole('USER','ADMIN','SERVICE')")
  @GetMapping("/recommend")
  public List<RoomResponse> recommend(
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
      @RequestParam(required = false) Long hotelId,
      @RequestParam(required = false) Integer minCapacity,
      @RequestParam(defaultValue = "10") @Min(1) @Max(50) int limit) {
    return roomService.recommend(
        new RoomSearchCriteria(hotelId, minCapacity, true, startDate, endDate), limit);
  }

  @Operation(summary = "Номер по id")
  @ApiResponse(responseCode = "200", description = "Номер")
  @ApiResponse(
      responseCode = "404",
      description = "ROOM_NOT_FOUND",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PreAuthorize("hasAnyRole('USER','ADMIN')")
  @GetMapping("/{id}")
  public RoomResponse findById(@PathVariable Long id) {
    return roomService.findById(id);
  }

  @Operation(summary = "Частично изменить номер (ADMIN)")
  @ApiResponse(responseCode = "200", description = "Номер изменён")
  @ApiResponse(
      responseCode = "400",
      description = "Ошибка валидации",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "403",
      description = "Нужна роль ADMIN",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "404",
      description = "ROOM_NOT_FOUND",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "409",
      description = "ROOM_NUMBER_TAKEN",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PreAuthorize("hasRole('ADMIN')")
  @PatchMapping("/{id}")
  public RoomResponse update(@PathVariable Long id, @Valid @RequestBody RoomPatchRequest request) {
    return roomService.update(id, request);
  }

  @Operation(summary = "Удалить номер (ADMIN)")
  @ApiResponse(responseCode = "204", description = "Номер удалён")
  @ApiResponse(
      responseCode = "403",
      description = "Нужна роль ADMIN",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "404",
      description = "ROOM_NOT_FOUND",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "409",
      description = "ROOM_HAS_ACTIVE_RESERVATIONS",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PreAuthorize("hasRole('ADMIN')")
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> delete(@PathVariable Long id) {
    roomService.delete(id);
    return ResponseEntity.noContent().build();
  }
}
