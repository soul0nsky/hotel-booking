package ru.mifi.hotelbooking.booking.security;

import org.springframework.core.MethodParameter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

@Component
public class AuthenticatedUserArgumentResolver implements HandlerMethodArgumentResolver {

  static final String UID_CLAIM = "uid";
  static final String ADMIN_AUTHORITY = "ROLE_ADMIN";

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
    // Что пользователь из uid ещё существует, проверил ExistingUserJwtAuthenticationConverter.
    return new AuthenticatedUser(uid.longValue(), isAdmin(authentication));
  }

  private static boolean isAdmin(Authentication authentication) {
    return authentication.getAuthorities().stream()
        .map(GrantedAuthority::getAuthority)
        .anyMatch(ADMIN_AUTHORITY::equals);
  }
}
