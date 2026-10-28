package ru.mifi.hotelbooking.booking.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

// SPIKE: заменить в фазе 3
/** Вход для спайка: два захардкоженных пользователя вместо БД и хеша пароля. */
@Service
public class SpikeAuthService {

  private static final String PASSWORD = "spike";

  private static final Map<String, SpikeUser> USERS =
      Map.of(
          "spike-user", new SpikeUser(1L, List.of("USER")),
          "spike-admin", new SpikeUser(2L, List.of("ADMIN")));

  private final JwtService jwtService;

  public SpikeAuthService(JwtService jwtService) {
    this.jwtService = jwtService;
  }

  /** Токен при верной паре логин/пароль, иначе пусто. */
  public Optional<String> login(String username, String password) {
    SpikeUser user = username == null ? null : USERS.get(username);
    if (user == null || !passwordMatches(password)) {
      return Optional.empty();
    }
    return Optional.of(jwtService.issue(username, user.id(), user.roles()));
  }

  private static boolean passwordMatches(String password) {
    return password != null
        && MessageDigest.isEqual(
            PASSWORD.getBytes(StandardCharsets.UTF_8), password.getBytes(StandardCharsets.UTF_8));
  }

  private record SpikeUser(long id, List<String> roles) {}
}
