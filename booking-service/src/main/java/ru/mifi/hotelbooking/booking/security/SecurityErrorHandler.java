package ru.mifi.hotelbooking.booking.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import ru.mifi.hotelbooking.booking.exception.ErrorCode;
import ru.mifi.hotelbooking.booking.exception.ErrorDto;
import ru.mifi.hotelbooking.booking.exception.GlobalExceptionHandler;

/**
 * 401 и 403 из фильтров безопасности в формате {@link ErrorDto}: эти исключения возникают до
 * контроллера, {@code @RestControllerAdvice} их не видит.
 */
public class SecurityErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

  private final ObjectMapper objectMapper;
  private final Clock clock;

  public SecurityErrorHandler(ObjectMapper objectMapper, Clock clock) {
    this.objectMapper = objectMapper;
    this.clock = clock;
  }

  /** Причину (нет токена, подпись, срок, удалённый пользователь) наружу не сообщаем. */
  @Override
  public void commence(
      HttpServletRequest request,
      HttpServletResponse response,
      AuthenticationException authException)
      throws IOException {
    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
    write(request, response, ErrorCode.UNAUTHORIZED, "Authentication required");
  }

  @Override
  public void handle(
      HttpServletRequest request,
      HttpServletResponse response,
      AccessDeniedException accessDeniedException)
      throws IOException {
    write(request, response, ErrorCode.FORBIDDEN, "Access denied");
  }

  private void write(
      HttpServletRequest request, HttpServletResponse response, ErrorCode code, String message)
      throws IOException {
    ErrorDto error =
        new ErrorDto(
            clock.instant(),
            code.status().value(),
            code.name(),
            message,
            request.getRequestURI(),
            MDC.get(GlobalExceptionHandler.TRACE_ID_MDC_KEY),
            null);
    response.setStatus(code.status().value());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    objectMapper.writeValue(response.getOutputStream(), error);
  }
}
