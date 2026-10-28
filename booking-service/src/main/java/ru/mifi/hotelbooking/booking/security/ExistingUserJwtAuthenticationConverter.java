package ru.mifi.hotelbooking.booking.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import ru.mifi.hotelbooking.booking.repository.UserRepository;

/**
 * Роли из claim {@code roles} → {@code ROLE_*} и проверка, что пользователь из {@code uid} ещё есть
 * в БД. Токен живёт час, а пользователя могут удалить раньше: такой токен — 401 (errors.md, C9).
 * Конвертер вызывается при аутентификации каждого запроса с токеном, поэтому проверка одна на все
 * эндпойнты, а не только на те, что берут текущего пользователя аргументом.
 */
public class ExistingUserJwtAuthenticationConverter
    implements Converter<Jwt, AbstractAuthenticationToken> {

  private final JwtAuthenticationConverter delegate = rolesConverter();
  private final UserRepository userRepository;

  public ExistingUserJwtAuthenticationConverter(UserRepository userRepository) {
    this.userRepository = userRepository;
  }

  /**
   * Сервисный токен (ADR-003) без {@code uid} проверку не проходит намеренно: пользователя у него
   * нет, а доступ ему ограничивают роли. {@link InvalidBearerTokenException} уходит в entry point
   * Resource Server → 401 {@code UNAUTHORIZED}.
   */
  @Override
  public AbstractAuthenticationToken convert(Jwt jwt) {
    if (jwt.getClaim(AuthenticatedUserArgumentResolver.UID_CLAIM) instanceof Number uid
        && !userRepository.existsById(uid.longValue())) {
      throw new InvalidBearerTokenException("User from token no longer exists");
    }
    return delegate.convert(jwt);
  }

  private static JwtAuthenticationConverter rolesConverter() {
    JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
    authorities.setAuthoritiesClaimName("roles");
    authorities.setAuthorityPrefix("ROLE_");
    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(authorities);
    return converter;
  }
}
