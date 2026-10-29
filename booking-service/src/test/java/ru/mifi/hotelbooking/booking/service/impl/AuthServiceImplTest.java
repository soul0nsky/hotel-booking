package ru.mifi.hotelbooking.booking.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import ru.mifi.hotelbooking.booking.dto.AuthResponse;
import ru.mifi.hotelbooking.booking.dto.CreateUserRequest;
import ru.mifi.hotelbooking.booking.dto.LoginRequest;
import ru.mifi.hotelbooking.booking.dto.RegisterRequest;
import ru.mifi.hotelbooking.booking.dto.UserResponse;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.exception.ConflictException;
import ru.mifi.hotelbooking.booking.exception.ErrorCode;
import ru.mifi.hotelbooking.booking.exception.UnauthorizedException;
import ru.mifi.hotelbooking.booking.repository.UserRepository;
import ru.mifi.hotelbooking.booking.security.JwtService;
import ru.mifi.hotelbooking.booking.service.UserService;

/**
 * Конструктор считает фиктивный хэш, поэтому моки создаются до сервиса, а не через @InjectMocks.
 */
class AuthServiceImplTest {

  private static final String DUMMY_HASH = "$2a$10$dummy";

  private final UserService userService = mock(UserService.class);
  private final UserRepository userRepository = mock(UserRepository.class);
  private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
  private final JwtService jwtService = mock(JwtService.class);

  private AuthServiceImpl authService;

  @BeforeEach
  void setUp() {
    given(passwordEncoder.encode(any())).willReturn(DUMMY_HASH);
    given(jwtService.ttlSeconds()).willReturn(3600L);
    authService = new AuthServiceImpl(userService, userRepository, passwordEncoder, jwtService);
  }

  @Test
  @DisplayName("Регистрация создаёт пользователя с ролью USER и выдаёт токен с его id из БД")
  void register_createsUserRoleAndIssuesTokenWithDbId() {
    // given
    given(userService.create(new CreateUserRequest("alice", "secret123", Role.USER)))
        .willReturn(new UserResponse(42L, "alice", Role.USER, Instant.EPOCH));
    given(jwtService.issue("alice", 42L, List.of("USER"))).willReturn("token");

    // when
    AuthResponse response = authService.register(new RegisterRequest("alice", "secret123"));

    // then
    assertThat(response).isEqualTo(new AuthResponse("token", "Bearer", 3600));
  }

  @Test
  @DisplayName("Регистрация занятого логина пробрасывает USERNAME_TAKEN, токен не выдаётся")
  void register_usernameTaken_throwsConflict() {
    // given
    given(userService.create(any())).willThrow(ConflictException.usernameTaken("alice"));

    // when / then
    assertThatThrownBy(() -> authService.register(new RegisterRequest("alice", "secret123")))
        .isInstanceOf(ConflictException.class)
        .extracting("code")
        .isEqualTo(ErrorCode.USERNAME_TAKEN);
    verify(jwtService, never()).issue(any(), anyLong(), any());
  }

  @Test
  @DisplayName("Верный пароль — токен с ролью и id пользователя из БД")
  void login_validPassword_issuesTokenWithRoleAndId() {
    // given
    given(userRepository.findByUsername("admin"))
        .willReturn(Optional.of(user(1L, "admin", "$2a$10$admin", Role.ADMIN)));
    given(passwordEncoder.matches("admin12345", "$2a$10$admin")).willReturn(true);
    given(jwtService.issue("admin", 1L, List.of("ADMIN"))).willReturn("token");

    // when
    AuthResponse response = authService.login(new LoginRequest("admin", "admin12345"));

    // then
    assertThat(response.accessToken()).isEqualTo("token");
    assertThat(response.expiresIn()).isEqualTo(3600);
  }

  @Test
  @DisplayName("Неверный пароль — INVALID_CREDENTIALS")
  void login_wrongPassword_throwsInvalidCredentials() {
    // given
    given(userRepository.findByUsername("alice"))
        .willReturn(Optional.of(user(2L, "alice", "$2a$10$alice", Role.USER)));
    given(passwordEncoder.matches("wrong", "$2a$10$alice")).willReturn(false);

    // when / then
    assertThatThrownBy(() -> authService.login(new LoginRequest("alice", "wrong")))
        .isInstanceOf(UnauthorizedException.class)
        .extracting("code")
        .isEqualTo(ErrorCode.INVALID_CREDENTIALS);
  }

  @Test
  @DisplayName("Неизвестный логин — тот же INVALID_CREDENTIALS, но пароль всё равно сверяется")
  void login_unknownUser_runsDummyMatchAndThrowsInvalidCredentials() {
    // given
    given(userRepository.findByUsername("ghost")).willReturn(Optional.empty());
    // Даже если фиктивный хэш вдруг совпал — неизвестный логин не входит.
    given(passwordEncoder.matches("secret123", DUMMY_HASH)).willReturn(true);

    // when / then
    assertThatThrownBy(() -> authService.login(new LoginRequest("ghost", "secret123")))
        .isInstanceOf(UnauthorizedException.class)
        .hasMessage("Invalid username or password");
    verify(passwordEncoder).matches("secret123", DUMMY_HASH);
  }

  private static User user(Long id, String username, String hash, Role role) {
    User user = new User();
    user.setId(id);
    user.setUsername(username);
    user.setPassword(hash);
    user.setRole(role);
    return user;
  }
}
