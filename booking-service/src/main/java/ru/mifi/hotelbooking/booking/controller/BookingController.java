package ru.mifi.hotelbooking.booking.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import ru.mifi.hotelbooking.booking.client.dto.RecommendQuery;
import ru.mifi.hotelbooking.booking.client.dto.RoomResponse;
import ru.mifi.hotelbooking.booking.dto.BookingResponse;
import ru.mifi.hotelbooking.booking.dto.CreateBookingRequest;
import ru.mifi.hotelbooking.booking.dto.PageResponse;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.exception.ErrorDto;
import ru.mifi.hotelbooking.booking.security.AuthenticatedUser;
import ru.mifi.hotelbooking.booking.service.BookingCreation;
import ru.mifi.hotelbooking.booking.service.BookingQueryService;
import ru.mifi.hotelbooking.booking.service.BookingService;
import ru.mifi.hotelbooking.booking.service.RoomRecommendationService;

@Tag(name = "Bookings", description = "Бронирования текущего пользователя")
@RestController
@RequestMapping("/api/bookings")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('USER', 'ADMIN')")
@ApiResponse(
    responseCode = "401",
    description = "Нет токена или он невалиден",
    content = @Content(schema = @Schema(implementation = ErrorDto.class)))
public class BookingController {

  private final BookingQueryService bookingQueryService;
  private final BookingService bookingService;
  private final RoomRecommendationService roomRecommendationService;

  @Operation(
      summary = "Забронировать номер (сага): вручную по roomId или автоподбором",
      description =
          "Идемпотентно по requestId: повтор того же пользователя с тем же ключом — 200 с той же"
              + " бронью в текущем статусе. Отменённая сагой бронь остаётся в истории, её id — в"
              + " message ошибки.")
  @ApiResponse(responseCode = "201", description = "Бронь CONFIRMED; заголовок Location")
  @ApiResponse(responseCode = "200", description = "Повтор requestId: существующая бронь")
  @ApiResponse(
      responseCode = "400",
      description = "VALIDATION_FAILED — даты, roomId без автоподбора; BAD_REQUEST — битый JSON",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "404",
      description = "ROOM_NOT_FOUND — бронь CANCELLED",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "409",
      description =
          "ROOM_ALREADY_BOOKED / ROOM_UNAVAILABLE / RESERVATION_RELEASED / NO_ROOMS_AVAILABLE —"
              + " бронь CANCELLED",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "503",
      description = "HOTEL_UNAVAILABLE — Hotel не ответил, бронь CANCELLED, блокировка снята",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PostMapping
  public ResponseEntity<BookingResponse> createBooking(
      AuthenticatedUser currentUser, @Valid @RequestBody CreateBookingRequest request) {
    BookingCreation creation = bookingService.create(currentUser.id(), request);
    if (!creation.created()) {
      return ResponseEntity.ok(creation.booking());
    }
    URI location =
        ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{id}")
            .buildAndExpand(creation.booking().id())
            .toUri();
    return ResponseEntity.created(location).body(creation.booking());
  }

  @Operation(summary = "Свои брони (и для ADMIN); sort: createdAt, startDate, id")
  @ApiResponse(responseCode = "200", description = "Страница броней текущего пользователя")
  @ApiResponse(
      responseCode = "400",
      description = "Неверный статус, параметры страницы или сортировки",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @GetMapping
  public PageResponse<BookingResponse> getBookings(
      AuthenticatedUser currentUser,
      @Parameter(description = "Фильтр по статусу") @RequestParam(required = false)
          BookingStatus status,
      @ParameterObject
          @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
          Pageable pageable) {
    return bookingQueryService.findOwn(currentUser.id(), status, pageable);
  }

  @Operation(summary = "Бронь по id: своя; ADMIN — любая")
  @ApiResponse(responseCode = "200", description = "Бронь")
  @ApiResponse(
      responseCode = "404",
      description = "BOOKING_NOT_FOUND — нет брони или она чужая",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @GetMapping("/{id}")
  public BookingResponse getBooking(AuthenticatedUser currentUser, @PathVariable Long id) {
    return bookingQueryService.findById(id, currentUser);
  }

  @Operation(
      summary = "Отменить бронь: свою; ADMIN — любую",
      description =
          "Только будущую CONFIRMED: блокировка в Hotel снимается (неуспех добирает reaper)."
              + " CANCELLED возвращается без изменений.")
  @ApiResponse(responseCode = "200", description = "Бронь в статусе CANCELLED")
  @ApiResponse(
      responseCode = "404",
      description = "BOOKING_NOT_FOUND — нет брони или она чужая",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "409",
      description =
          "BOOKING_IN_PROGRESS — бронь PENDING; BOOKING_ALREADY_STARTED — startDate не позже"
              + " сегодня",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @DeleteMapping("/{id}")
  public BookingResponse cancelBooking(AuthenticatedUser currentUser, @PathVariable Long id) {
    return bookingService.cancel(id, currentUser);
  }

  @Operation(
      summary = "Рекомендованные номера на даты: times_booked по возрастанию, затем id",
      description = "Прокси Hotel GET /api/rooms/recommend: параметры и порядок — как у Hotel.")
  @ApiResponse(responseCode = "200", description = "Список номеров в порядке Hotel")
  @ApiResponse(
      responseCode = "400",
      description = "BAD_REQUEST / VALIDATION_FAILED — параметры; ошибка Hotel с его fieldErrors",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "503",
      description = "HOTEL_UNAVAILABLE — Hotel не ответил или breaker открыт",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @GetMapping("/recommendations")
  public List<RoomResponse> getRecommendations(
      @Parameter(description = "Дата заезда")
          @RequestParam
          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate startDate,
      @Parameter(description = "Дата выезда")
          @RequestParam
          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate endDate,
      @Parameter(description = "Только номера этого отеля") @RequestParam(required = false)
          Long hotelId,
      @Parameter(description = "Минимальная вместимость") @RequestParam(required = false)
          Integer minCapacity,
      @Parameter(description = "Сколько номеров вернуть, 1…50 (по умолчанию 10)")
          @RequestParam(required = false)
          Integer limit) {
    return roomRecommendationService.recommend(
        new RecommendQuery(startDate, endDate, hotelId, minCapacity, limit));
  }
}
