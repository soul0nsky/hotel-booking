package ru.mifi.hotelbooking.booking.security;

import lombok.RequiredArgsConstructor;
import org.springframework.core.MethodParameter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import ru.mifi.hotelbooking.booking.repository.UserRepository;

@Component
@RequiredArgsConstructor
public class AuthenticatedUserArgumentResolver implements HandlerMethodArgumentResolver {

  static final String UID_CLAIM = "uid";
  static final String ADMIN_AUTHORITY = "ROLE_ADMIN";

  private final UserRepository userRepository;

  @Override
  public boolean supportsParameter(MethodParameter parameter) {
    return AuthenticatedUser.class.equals(parameter.getParameterType());
  }

  @Override
  public AuthenticatedUser resolveArgument(
      MethodParameter parameter,
      ModelAndViewContainer mavContainer,
      NativeWebRequest webRequest,
      WebDataBinderFactory binderFactory) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
      throw new AuthenticationCredentialsNotFoundException("No user token");
    }
    // Аргументы резолвятся до @PreAuthorize, поэтому сервисный токен (валиден, но без uid) должен
    // получить здесь тот же 403, что дала бы проверка роли, а не 401 или 500.
    if (!(jwt.getClaim(UID_CLAIM) instanceof Number uid)) {
      throw new AccessDeniedException("Token does not belong to a user");
    }
    // Токен живёт час, а пользователя могут удалить раньше: такой токен — 401 (контракт, C9), и
    // проверка здесь одна на все эндпойнты, которым нужен текущий пользователь.
    // AuthenticationException уходит из MVC в ExceptionTranslationFilter → entry point.
    if (!userRepository.existsById(uid.longValue())) {
      throw new UsernameNotFoundException("User from token no longer exists");
    }
    return new AuthenticatedUser(uid.longValue(), isAdmin(authentication));
  }

  private static boolean isAdmin(Authentication authentication) {
    return authentication.getAuthorities().stream()
        .map(GrantedAuthority::getAuthority)
        .anyMatch(ADMIN_AUTHORITY::equals);
  }
}
