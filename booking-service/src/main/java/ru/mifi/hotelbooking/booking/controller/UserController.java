package ru.mifi.hotelbooking.booking.controller;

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
import org.springframework.data.domain.Sort;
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
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import ru.mifi.hotelbooking.booking.dto.CreateUserRequest;
import ru.mifi.hotelbooking.booking.dto.PageResponse;
import ru.mifi.hotelbooking.booking.dto.UpdateUserRequest;
import ru.mifi.hotelbooking.booking.dto.UserResponse;
import ru.mifi.hotelbooking.booking.exception.ErrorDto;
import ru.mifi.hotelbooking.booking.service.UserService;

@Tag(name = "Users", description = "Управление пользователями (ADMIN)")
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@ApiResponse(
    responseCode = "401",
    description = "Нет токена или он невалиден",
    content = @Content(schema = @Schema(implementation = ErrorDto.class)))
@ApiResponse(
    responseCode = "403",
    description = "Нужна роль ADMIN",
    content = @Content(schema = @Schema(implementation = ErrorDto.class)))
public class UserController {

  private final UserService userService;

  @Operation(summary = "Список пользователей; sort: id, username, createdAt")
  @ApiResponse(responseCode = "200", description = "Страница пользователей")
  @ApiResponse(
      responseCode = "400",
      description = "Неверные параметры страницы или сортировки",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @GetMapping
  public PageResponse<UserResponse> getUsers(
      @ParameterObject @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.ASC)
          Pageable pageable) {
    return userService.findAll(pageable);
  }

  @Operation(summary = "Пользователь по id")
  @ApiResponse(responseCode = "200", description = "Пользователь")
  @ApiResponse(
      responseCode = "404",
      description = "USER_NOT_FOUND",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @GetMapping("/{id}")
  public UserResponse getUser(@PathVariable Long id) {
    return userService.findById(id);
  }

  @Operation(summary = "Создать пользователя с заданной ролью")
  @ApiResponse(responseCode = "201", description = "Создан; заголовок Location")
  @ApiResponse(
      responseCode = "400",
      description = "VALIDATION_FAILED / BAD_REQUEST",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "409",
      description = "USERNAME_TAKEN",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PostMapping
  public ResponseEntity<UserResponse> createUser(@Valid @RequestBody CreateUserRequest request) {
    UserResponse created = userService.create(request);
    URI location =
        ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{id}")
            .buildAndExpand(created.id())
            .toUri();
    return ResponseEntity.created(location).body(created);
  }

  @Operation(summary = "Частично изменить пользователя; null — не менять")
  @ApiResponse(responseCode = "200", description = "Изменённый пользователь")
  @ApiResponse(
      responseCode = "400",
      description = "VALIDATION_FAILED / BAD_REQUEST",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "404",
      description = "USER_NOT_FOUND",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "409",
      description = "USERNAME_TAKEN",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @PatchMapping("/{id}")
  public UserResponse updateUser(
      @PathVariable Long id, @Valid @RequestBody UpdateUserRequest request) {
    return userService.update(id, request);
  }

  @Operation(summary = "Удалить пользователя без броней")
  @ApiResponse(responseCode = "204", description = "Удалён")
  @ApiResponse(
      responseCode = "404",
      description = "USER_NOT_FOUND",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @ApiResponse(
      responseCode = "409",
      description = "USER_HAS_BOOKINGS",
      content = @Content(schema = @Schema(implementation = ErrorDto.class)))
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> deleteUser(@PathVariable Long id) {
    userService.delete(id);
    return ResponseEntity.noContent().build();
  }
}
