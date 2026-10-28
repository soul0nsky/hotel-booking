package ru.mifi.hotelbooking.hotel.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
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
import ru.mifi.hotelbooking.hotel.dto.HotelPatchRequest;
import ru.mifi.hotelbooking.hotel.dto.HotelRequest;
import ru.mifi.hotelbooking.hotel.dto.HotelResponse;
import ru.mifi.hotelbooking.hotel.dto.PageResponse;
import ru.mifi.hotelbooking.hotel.exception.ErrorDto;
import ru.mifi.hotelbooking.hotel.service.HotelService;

@Tag(name = "Hotels", description = "Управление отелями")
@RestController
@RequestMapping("/api/hotels")
@RequiredArgsConstructor
public class HotelController {

  private final HotelService hotelService;

  @Operation(summary = "Создать отель (ADMIN)")
  @ApiResponse(responseCode = "201", description = "Отель создан, Location — его адрес")
  @ApiResponse(
      responseCode = "400",
      description = "Ошибка валидации",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "403",
      description = "Нужна роль ADMIN",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PreAuthorize("hasRole('ADMIN')")
  @PostMapping
  public ResponseEntity<HotelResponse> create(@Valid @RequestBody HotelRequest request) {
    HotelResponse created = hotelService.create(request);
    URI location =
        ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{id}")
            .buildAndExpand(created.id())
            .toUri();
    return ResponseEntity.created(location).body(created);
  }

  @Operation(
      summary = "Список отелей",
      description =
          "city — точное совпадение без учёта регистра, name — подстрока без учёта регистра;"
              + " sort ∈ id, name, city, createdAt")
  @ApiResponse(responseCode = "200", description = "Страница отелей")
  @ApiResponse(
      responseCode = "400",
      description = "Неверный параметр или поле сортировки",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PreAuthorize("hasAnyRole('USER','ADMIN')")
  @GetMapping
  public PageResponse<HotelResponse> findAll(
      @RequestParam(required = false) String city,
      @RequestParam(required = false) String name,
      @ParameterObject @PageableDefault(size = 20, sort = "id") Pageable pageable) {
    return hotelService.findAll(city, name, pageable);
  }

  @Operation(summary = "Отель по id")
  @ApiResponse(responseCode = "200", description = "Отель")
  @ApiResponse(
      responseCode = "404",
      description = "HOTEL_NOT_FOUND",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PreAuthorize("hasAnyRole('USER','ADMIN')")
  @GetMapping("/{id}")
  public HotelResponse findById(@PathVariable Long id) {
    return hotelService.findById(id);
  }

  @Operation(summary = "Частично изменить отель (ADMIN)")
  @ApiResponse(responseCode = "200", description = "Отель изменён")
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
  @PreAuthorize("hasRole('ADMIN')")
  @PatchMapping("/{id}")
  public HotelResponse update(
      @PathVariable Long id, @Valid @RequestBody HotelPatchRequest request) {
    return hotelService.update(id, request);
  }

  @Operation(summary = "Удалить отель с номерами (ADMIN)")
  @ApiResponse(responseCode = "204", description = "Отель удалён")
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
      description = "HOTEL_HAS_ACTIVE_RESERVATIONS",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PreAuthorize("hasRole('ADMIN')")
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> delete(@PathVariable Long id) {
    hotelService.delete(id);
    return ResponseEntity.noContent().build();
  }
}
