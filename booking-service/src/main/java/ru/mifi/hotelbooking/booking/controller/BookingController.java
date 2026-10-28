package ru.mifi.hotelbooking.booking.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.mifi.hotelbooking.booking.dto.BookingResponse;
import ru.mifi.hotelbooking.booking.dto.PageResponse;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.exception.ErrorDto;
import ru.mifi.hotelbooking.booking.security.AuthenticatedUser;
import ru.mifi.hotelbooking.booking.service.BookingQueryService;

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
}
