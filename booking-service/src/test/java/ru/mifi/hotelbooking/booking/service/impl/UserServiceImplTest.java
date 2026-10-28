package ru.mifi.hotelbooking.booking.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import ru.mifi.hotelbooking.booking.dto.CreateUserRequest;
import ru.mifi.hotelbooking.booking.dto.UpdateUserRequest;
import ru.mifi.hotelbooking.booking.dto.UserResponse;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.exception.BadRequestException;
import ru.mifi.hotelbooking.booking.exception.ConflictException;
import ru.mifi.hotelbooking.booking.exception.ErrorCode;
import ru.mifi.hotelbooking.booking.exception.NotFoundException;
import ru.mifi.hotelbooking.booking.mapper.UserMapper;
import ru.mifi.hotelbooking.booking.repository.BookingRepository;
import ru.mifi.hotelbooking.booking.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

  @Mock private UserRepository userRepository;
  @Mock private BookingRepository bookingRepository;
  @Mock private PasswordEncoder passwordEncoder;

  private UserServiceImpl userService;

  @BeforeEach
  void setUp() {
    userService =
        new UserServiceImpl(
            userRepository,
            bookingRepository,
            passwordEncoder,
            Mappers.getMapper(UserMapper.class));
  }

  @Test
  @DisplayName("Создание: пароль сохраняется только BCrypt-хэшем, в ответе его нет")
  void create_valid_storesEncodedPassword() {
    // given
    given(userRepository.existsByUsername("alice")).willReturn(false);
    given(passwordEncoder.encode("secret123")).willReturn("$2a$10$hash");
    given(userRepository.saveAndFlush(any())).willAnswer(inv -> withId(inv.getArgument(0), 100L));

    // when
    UserResponse response =
        userService.create(new CreateUserRequest("alice", "secret123", Role.ADMIN));

    // then
    ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
    verify(userRepository).saveAndFlush(saved.capture());
    assertThat(saved.getValue().getPassword()).isEqualTo("$2a$10$hash");
    assertThat(saved.getValue().getRole()).isEqualTo(Role.ADMIN);
    assertThat(response.id()).isEqualTo(100L);
    assertThat(response.username()).isEqualTo("alice");
  }

  @Test
  @DisplayName("Создание с занятым логином — USERNAME_TAKEN, ничего не сохраняется")
  void create_usernameTaken_throwsConflict() {
    // given
    given(userRepository.existsByUsername("alice")).willReturn(true);

    // when / then
    assertThatThrownBy(
            () -> userService.create(new CreateUserRequest("alice", "secret123", Role.USER)))
        .isInstanceOf(ConflictException.class)
        .extracting("code")
        .isEqualTo(ErrorCode.USERNAME_TAKEN);
    verify(userRepository, never()).saveAndFlush(any());
  }

  @Test
  @DisplayName("Гонка за логин: нарушение UNIQUE в БД превращается в USERNAME_TAKEN")
  void create_uniqueViolationOnFlush_throwsConflict() {
    // given
    given(userRepository.existsByUsername("alice")).willReturn(false);
    given(passwordEncoder.encode(any())).willReturn("$2a$10$hash");
    given(userRepository.saveAndFlush(any()))
        .willThrow(new DataIntegrityViolationException("uq_users_username"));

    // when / then
    assertThatThrownBy(
            () -> userService.create(new CreateUserRequest("alice", "secret123", Role.USER)))
        .isInstanceOf(ConflictException.class)
        .extracting("code")
        .isEqualTo(ErrorCode.USERNAME_TAKEN);
  }

  @Test
  @DisplayName("PATCH меняет только переданные поля")
  void update_onlyRole_keepsUsernameAndPassword() {
    // given
    User user = user(2L, "user1", "$2a$10$old", Role.USER);
    given(userRepository.findById(2L)).willReturn(Optional.of(user));
    given(userRepository.saveAndFlush(user)).willReturn(user);

    // when
    UserResponse response = userService.update(2L, new UpdateUserRequest(null, null, Role.ADMIN));

    // then
    assertThat(response.role()).isEqualTo(Role.ADMIN);
    assertThat(user.getUsername()).isEqualTo("user1");
    assertThat(user.getPassword()).isEqualTo("$2a$10$old");
    verify(passwordEncoder, never()).encode(any());
  }

  @Test
  @DisplayName("PATCH пароля сохраняет новый хэш")
  void update_password_encodesNewPassword() {
    // given
    User user = user(2L, "user1", "$2a$10$old", Role.USER);
    given(userRepository.findById(2L)).willReturn(Optional.of(user));
    given(passwordEncoder.encode("newSecret1")).willReturn("$2a$10$new");
    given(userRepository.saveAndFlush(user)).willReturn(user);

    // when
    userService.update(2L, new UpdateUserRequest(null, "newSecret1", null));

    // then
    assertThat(user.getPassword()).isEqualTo("$2a$10$new");
  }

  @Test
  @DisplayName("PATCH своим же логином не считается конфликтом")
  void update_sameUsername_noConflict() {
    // given
    User user = user(2L, "user1", "$2a$10$old", Role.USER);
    given(userRepository.findById(2L)).willReturn(Optional.of(user));
    given(userRepository.saveAndFlush(user)).willReturn(user);

    // when
    UserResponse response = userService.update(2L, new UpdateUserRequest("user1", null, null));

    // then
    assertThat(response.username()).isEqualTo("user1");
    verify(userRepository, never()).existsByUsernameAndIdNot(any(), any());
  }

  @Test
  @DisplayName("PATCH на логин другого пользователя — USERNAME_TAKEN")
  void update_usernameOfAnotherUser_throwsConflict() {
    // given
    given(userRepository.findById(2L))
        .willReturn(Optional.of(user(2L, "user1", "$2a$10$old", Role.USER)));
    given(userRepository.existsByUsernameAndIdNot("user2", 2L)).willReturn(true);

    // when / then
    assertThatThrownBy(() -> userService.update(2L, new UpdateUserRequest("user2", null, null)))
        .isInstanceOf(ConflictException.class)
        .extracting("code")
        .isEqualTo(ErrorCode.USERNAME_TAKEN);
  }

  @Test
  @DisplayName("PATCH несуществующего — USER_NOT_FOUND")
  void update_missing_throwsNotFound() {
    // given
    given(userRepository.findById(42L)).willReturn(Optional.empty());

    // when / then
    assertThatThrownBy(() -> userService.update(42L, new UpdateUserRequest(null, null, null)))
        .isInstanceOf(NotFoundException.class)
        .extracting("code")
        .isEqualTo(ErrorCode.USER_NOT_FOUND);
  }

  @Test
  @DisplayName("Удаление пользователя с бронями — USER_HAS_BOOKINGS, удаления нет")
  void delete_withBookings_throwsConflict() {
    // given
    given(userRepository.findById(2L))
        .willReturn(Optional.of(user(2L, "user1", "$2a$10$old", Role.USER)));
    given(bookingRepository.existsByUserId(2L)).willReturn(true);

    // when / then
    assertThatThrownBy(() -> userService.delete(2L))
        .isInstanceOf(ConflictException.class)
        .extracting("code")
        .isEqualTo(ErrorCode.USER_HAS_BOOKINGS);
    verify(userRepository, never()).delete(any());
  }

  @Test
  @DisplayName("Удаление пользователя без броней удаляет его")
  void delete_withoutBookings_deletes() {
    // given
    User user = user(2L, "user1", "$2a$10$old", Role.USER);
    given(userRepository.findById(2L)).willReturn(Optional.of(user));
    given(bookingRepository.existsByUserId(2L)).willReturn(false);

    // when
    userService.delete(2L);

    // then
    verify(userRepository).delete(user);
  }

  @Test
  @DisplayName("Удаление несуществующего — USER_NOT_FOUND")
  void delete_missing_throwsNotFound() {
    // given
    given(userRepository.findById(42L)).willReturn(Optional.empty());

    // when / then
    assertThatThrownBy(() -> userService.delete(42L))
        .isInstanceOf(NotFoundException.class)
        .extracting("code")
        .isEqualTo(ErrorCode.USER_NOT_FOUND);
  }

  @Test
  @DisplayName("Поиск по id несуществующего — USER_NOT_FOUND")
  void findById_missing_throwsNotFound() {
    // given
    given(userRepository.findById(42L)).willReturn(Optional.empty());

    // when / then
    assertThatThrownBy(() -> userService.findById(42L))
        .isInstanceOf(NotFoundException.class)
        .hasMessage("User 42 not found");
  }

  @Test
  @DisplayName("Список с разрешённой сортировкой возвращает PageResponse")
  void findAll_allowedSort_returnsPage() {
    // given
    var pageable = PageRequest.of(0, 20, Sort.by("username"));
    given(userRepository.findAll(pageable))
        .willReturn(new PageImpl<>(List.of(user(2L, "user1", "h", Role.USER)), pageable, 1));

    // when
    var page = userService.findAll(pageable);

    // then
    assertThat(page.content()).extracting(UserResponse::username).containsExactly("user1");
    assertThat(page.totalElements()).isEqualTo(1);
  }

  @Test
  @DisplayName("Сортировка по полю вне белого списка (password) — BAD_REQUEST")
  void findAll_sortByPassword_throwsBadRequest() {
    // given
    var pageable = PageRequest.of(0, 20, Sort.by("password"));

    // when / then
    assertThatThrownBy(() -> userService.findAll(pageable)).isInstanceOf(BadRequestException.class);
    verify(userRepository, never()).findAll(any(Pageable.class));
  }

  private static User user(Long id, String username, String password, Role role) {
    User user = new User();
    user.setId(id);
    user.setUsername(username);
    user.setPassword(password);
    user.setRole(role);
    user.setCreatedAt(Instant.parse("2026-10-01T10:00:00Z"));
    return user;
  }

  private static User withId(User user, Long id) {
    user.setId(id);
    return user;
  }
}
