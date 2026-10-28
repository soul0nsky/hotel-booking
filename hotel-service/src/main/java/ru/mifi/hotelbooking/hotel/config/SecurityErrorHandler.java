package ru.mifi.hotelbooking.hotel.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import ru.mifi.hotelbooking.hotel.exception.ErrorCode;
import ru.mifi.hotelbooking.hotel.exception.ErrorDto;

/**
 * 401 и 403, возникшие в фильтрах безопасности, — до контроллера, где {@code
 * GlobalExceptionHandler} их не видит. Заголовок {@code WWW-Authenticate: Bearer} ставят
 * стандартные обработчики Resource Server, тело — {@link ErrorDto} (errors.md).
 */
@Component
@RequiredArgsConstructor
public class SecurityErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

  private final BearerTokenAuthenticationEntryPoint bearerEntryPoint =
      new BearerTokenAuthenticationEntryPoint();
  private final BearerTokenAccessDeniedHandler bearerAccessDenied =
      new BearerTokenAccessDeniedHandler();

  private final ObjectMapper objectMapper;
  private final Clock clock;

  @Override
  public void commence(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException ex)
      throws IOException {
    bearerEntryPoint.commence(request, response, ex);
    write(response, request, ErrorCode.UNAUTHORIZED, "Authentication required");
  }

  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex)
      throws IOException {
    bearerAccessDenied.handle(request, response, ex);
    write(response, request, ErrorCode.FORBIDDEN, "Access denied");
  }

  private void write(
      HttpServletResponse response, HttpServletRequest request, ErrorCode code, String message)
      throws IOException {
    ErrorDto error =
        new ErrorDto(
            clock.instant(),
            code.getStatus().value(),
            code.name(),
            message,
            request.getRequestURI(),
            MDC.get("traceId"),
            null);
    response.setStatus(code.getStatus().value());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding("UTF-8");
    objectMapper.writeValue(response.getOutputStream(), error);
  }
}
