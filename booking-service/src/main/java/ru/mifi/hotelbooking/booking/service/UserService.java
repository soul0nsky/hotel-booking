package ru.mifi.hotelbooking.booking.service;

import org.springframework.data.domain.Pageable;
import ru.mifi.hotelbooking.booking.dto.CreateUserRequest;
import ru.mifi.hotelbooking.booking.dto.PageResponse;
import ru.mifi.hotelbooking.booking.dto.UpdateUserRequest;
import ru.mifi.hotelbooking.booking.dto.UserResponse;

/** Управление пользователями (ADMIN). */
public interface UserService {

  PageResponse<UserResponse> findAll(Pageable pageable);

  UserResponse findById(Long id);

  UserResponse create(CreateUserRequest request);

  UserResponse update(Long id, UpdateUserRequest request);

  void delete(Long id);
}
