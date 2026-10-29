package ru.mifi.hotelbooking.hotel.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import ru.mifi.hotelbooking.hotel.exception.ErrorCode;
import ru.mifi.hotelbooking.hotel.exception.ErrorDto;
import ru.mifi.hotelbooking.hotel.exception.ErrorDtos;

/**
 * 401 и 403, возникшие в фильтрах безопасности, — до контроллера, где {@code
 * GlobalExceptionHandler} их не видит; тело — {@link ErrorDto} (README §Эндпойнты).
 */
@Component
@RequiredArgsConstructor
public class SecurityErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

  private final ObjectMapper objectMapper;
  private final Clock clock;

  @Override
  public void commence(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException ex)
      throws IOException {
    // причину отказа клиенту не сообщаем: стандартный обработчик выдал бы её в error_description
    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
    write(response, request, ErrorCode.UNAUTHORIZED, "Authentication required");
  }

  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex)
      throws IOException {
    write(response, request, ErrorCode.FORBIDDEN, "Access denied");
  }

  private void write(
      HttpServletResponse response, HttpServletRequest request, ErrorCode code, String message)
      throws IOException {
    ErrorDto error = ErrorDtos.of(clock, code, message, request.getRequestURI(), null);
    response.setStatus(code.getStatus().value());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding("UTF-8");
    objectMapper.writeValue(response.getOutputStream(), error);
  }
}
