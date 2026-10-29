package ru.mifi.hotelbooking.booking.service.impl;

import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import ru.mifi.hotelbooking.booking.dto.AuthResponse;
import ru.mifi.hotelbooking.booking.dto.CreateUserRequest;
import ru.mifi.hotelbooking.booking.dto.LoginRequest;
import ru.mifi.hotelbooking.booking.dto.RegisterRequest;
import ru.mifi.hotelbooking.booking.dto.UserResponse;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.exception.UnauthorizedException;
import ru.mifi.hotelbooking.booking.repository.UserRepository;
import ru.mifi.hotelbooking.booking.service.AuthService;
import ru.mifi.hotelbooking.booking.service.JwtService;
import ru.mifi.hotelbooking.booking.service.UserService;

@Slf4j
@Service
public class AuthServiceImpl implements AuthService {

  private final UserService userService;
  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final JwtService jwtService;

  /**
   * Хэш, с которым сверяется пароль при неизвестном логине: тот же encoder и та же сила, поэтому
   * время ответа не выдаёт, существует ли логин.
   */
  private final String dummyHash;

  public AuthServiceImpl(
      UserService userService,
      UserRepository userRepository,
      PasswordEncoder passwordEncoder,
      JwtService jwtService) {
    this.userService = userService;
    this.userRepository = userRepository;
    this.passwordEncoder = passwordEncoder;
    this.jwtService = jwtService;
    this.dummyHash = passwordEncoder.encode("dummy-password-for-timing");
  }

  /** Создание (проверка логина, BCrypt, гонка на UNIQUE) — то же, что у ADMIN, только роль USER. */
  @Override
  public AuthResponse register(RegisterRequest request) {
    UserResponse created =
        userService.create(
            new CreateUserRequest(request.username(), request.password(), Role.USER));
    log.info("user {} registered", created.id());
    return issueToken(created.username(), created.id(), created.role());
  }

  /**
   * Без {@code @Transactional}: BCrypt (~0,1 с) не должен держать соединение пула. Сам {@code
   * findByUsername} тоже выполняется без транзакции — {@code readOnly} у {@code
   * SimpleJpaRepository} распространяется только на унаследованные CRUD-методы, query-методы Spring
   * Data его не наследуют; при {@code open-in-view: false} соединение берётся на время запроса и
   * сразу возвращается в пул, так что проверка пароля его не держит.
   */
  @Override
  public AuthResponse login(LoginRequest request) {
    Optional<User> user = userRepository.findByUsername(request.username());
    String hash = user.map(User::getPassword).orElse(dummyHash);
    boolean matches = passwordEncoder.matches(request.password(), hash);
    if (user.isEmpty() || !matches) {
      throw UnauthorizedException.invalidCredentials();
    }
    User found = user.get();
    return issueToken(found.getUsername(), found.getId(), found.getRole());
  }

  private AuthResponse issueToken(String username, Long userId, Role role) {
    String token = jwtService.issue(username, userId, List.of(role.name()));
    return AuthResponse.bearer(token, jwtService.ttlSeconds());
  }
}
