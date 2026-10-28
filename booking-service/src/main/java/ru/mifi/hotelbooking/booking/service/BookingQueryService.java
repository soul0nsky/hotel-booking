package ru.mifi.hotelbooking.booking.service;

import org.springframework.data.domain.Pageable;
import ru.mifi.hotelbooking.booking.dto.BookingResponse;
import ru.mifi.hotelbooking.booking.dto.PageResponse;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.security.AuthenticatedUser;

/** Чтение броней; создание и отмена (сага) — отдельный сервис. */
public interface BookingQueryService {

  /** Только брони пользователя {@code userId} — для ADMIN тоже. {@code status} необязателен. */
  PageResponse<BookingResponse> findOwn(Long userId, BookingStatus status, Pageable pageable);

  /** Чужая бронь для не-ADMIN — {@code BOOKING_NOT_FOUND}, как и несуществующая. */
  BookingResponse findById(Long id, AuthenticatedUser currentUser);
}
