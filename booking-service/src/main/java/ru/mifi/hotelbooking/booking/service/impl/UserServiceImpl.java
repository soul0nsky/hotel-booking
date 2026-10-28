package ru.mifi.hotelbooking.booking.service.impl;

import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.mifi.hotelbooking.booking.dto.CreateUserRequest;
import ru.mifi.hotelbooking.booking.dto.PageResponse;
import ru.mifi.hotelbooking.booking.dto.UpdateUserRequest;
import ru.mifi.hotelbooking.booking.dto.UserResponse;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.exception.ConflictException;
import ru.mifi.hotelbooking.booking.exception.NotFoundException;
import ru.mifi.hotelbooking.booking.mapper.UserMapper;
import ru.mifi.hotelbooking.booking.repository.BookingRepository;
import ru.mifi.hotelbooking.booking.repository.UserRepository;
import ru.mifi.hotelbooking.booking.service.UserService;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

  static final Set<String> SORTABLE_FIELDS = Set.of("id", "username", "createdAt");

  private final UserRepository userRepository;
  private final BookingRepository bookingRepository;
  private final PasswordEncoder passwordEncoder;
  private final UserMapper userMapper;

  @Override
  @Transactional(readOnly = true)
  public PageResponse<UserResponse> findAll(Pageable pageable) {
    SortWhitelist.check(pageable, SORTABLE_FIELDS);
    return PageResponse.from(userRepository.findAll(pageable).map(userMapper::toResponse));
  }

  @Override
  @Transactional(readOnly = true)
  public UserResponse findById(Long id) {
    return userMapper.toResponse(getUser(id));
  }

  @Override
  @Transactional
  public UserResponse create(CreateUserRequest request) {
    if (userRepository.existsByUsername(request.username())) {
      throw ConflictException.usernameTaken(request.username());
    }
    User user = userMapper.toEntity(request);
    user.setPassword(passwordEncoder.encode(request.password()));
    User saved = saveUnique(user);
    log.info("user {} created role={}", saved.getId(), saved.getRole());
    return userMapper.toResponse(saved);
  }

  @Override
  @Transactional
  public UserResponse update(Long id, UpdateUserRequest request) {
    User user = getUser(id);
    if (request.username() != null && !request.username().equals(user.getUsername())) {
      if (userRepository.existsByUsernameAndIdNot(request.username(), id)) {
        throw ConflictException.usernameTaken(request.username());
      }
      user.setUsername(request.username());
    }
    if (request.password() != null) {
      user.setPassword(passwordEncoder.encode(request.password()));
    }
    if (request.role() != null) {
      user.setRole(request.role());
    }
    User saved = saveUnique(user);
    log.info("user {} updated", id);
    return userMapper.toResponse(saved);
  }

  @Override
  @Transactional
  public void delete(Long id) {
    User user = getUser(id);
    // Брони — история загрузки отелей (ADR-007): пользователя с ними не удаляем, FK бы не дал.
    if (bookingRepository.existsByUserId(id)) {
      throw ConflictException.userHasBookings(id);
    }
    userRepository.delete(user);
    log.info("user {} deleted", id);
  }

  private User getUser(Long id) {
    return userRepository.findById(id).orElseThrow(() -> NotFoundException.user(id));
  }

  /** Проверка exists не защищает от гонки двух запросов: последнее слово за UNIQUE в БД. */
  private User saveUnique(User user) {
    try {
      return userRepository.saveAndFlush(user);
    } catch (DataIntegrityViolationException e) {
      throw ConflictException.usernameTaken(user.getUsername());
    }
  }
}
