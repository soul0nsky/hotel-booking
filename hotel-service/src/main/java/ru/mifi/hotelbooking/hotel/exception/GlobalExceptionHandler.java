package ru.mifi.hotelbooking.hotel.exception;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Все ошибки MVC и домена — в {@link ErrorDto}. Наследование от {@link
 * ResponseEntityExceptionHandler} гарантирует, что стандартные исключения Spring (405, 415, битый
 * JSON, нет параметра) не дойдут до обработчика {@code Exception} и не станут 500.
 */
@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  private static final String RETRY_AFTER_SECONDS = "1";

  private final Clock clock;

  @ExceptionHandler(DomainException.class)
  public ResponseEntity<ErrorDto> handleDomain(DomainException ex, HttpServletRequest request) {
    return build(ex.getCode(), ex.getMessage(), request, null);
  }

  // CannotAcquireLockException — подкласс; LOCK_TIMEOUT H2 короче read-timeout Booking, поэтому
  // Booking получает 503 и ретраит, а не уходит в тайм-аут (ADR-004)
  @ExceptionHandler(PessimisticLockingFailureException.class)
  public ResponseEntity<ErrorDto> handleLockTimeout(
      PessimisticLockingFailureException ex, HttpServletRequest request) {
    log.warn("Row lock not acquired on {} {}", request.getMethod(), request.getRequestURI());
    ErrorDto error = errorDto(ErrorCode.ROOM_BUSY, "Room is busy, retry later", request, null);
    return ResponseEntity.status(ErrorCode.ROOM_BUSY.getStatus())
        .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
        .contentType(MediaType.APPLICATION_JSON)
        .body(error);
  }

  // @PreAuthorize бросает исключение из контроллера: без своего обработчика его поймал бы
  // обработчик Exception и USER получил бы 500 вместо 403
  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<ErrorDto> handleAccessDenied(
      AccessDeniedException ex, HttpServletRequest request) {
    return build(ErrorCode.FORBIDDEN, "Access denied", request, null);
  }

  // 401 формирует AuthenticationEntryPoint цепочки безопасности: отдаём исключение обратно ей
  @ExceptionHandler(AuthenticationException.class)
  public void rethrowAuthentication(AuthenticationException ex) {
    throw ex;
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ErrorDto> handleUnexpected(Exception ex, HttpServletRequest request) {
    log.error("Unexpected error on {} {}", request.getMethod(), request.getRequestURI(), ex);
    return build(ErrorCode.INTERNAL_ERROR, ErrorDtos.UNEXPECTED, request, null);
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldErrorDto> fieldErrors =
        ex.getBindingResult().getFieldErrors().stream()
            .map(error -> new FieldErrorDto(error.getField(), error.getDefaultMessage()))
            .toList();
    return validationFailed(request, fieldErrors);
  }

  @Override
  protected ResponseEntity<Object> handleHandlerMethodValidationException(
      HandlerMethodValidationException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldErrorDto> fieldErrors =
        ex.getParameterValidationResults().stream()
            .flatMap(
                result ->
                    result.getResolvableErrors().stream()
                        .map(
                            error ->
                                new FieldErrorDto(
                                    fieldName(
                                        error, result.getMethodParameter().getParameterName()),
                                    error.getDefaultMessage())))
            .toList();
    return validationFailed(request, fieldErrors);
  }

  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception ex,
      @Nullable Object body,
      HttpHeaders headers,
      HttpStatusCode statusCode,
      WebRequest request) {
    ErrorCode code = MvcErrors.codeFor(ex, statusCode);
    String message =
        code == ErrorCode.INTERNAL_ERROR ? ErrorDtos.UNEXPECTED : MvcErrors.messageFor(ex, code);
    if (code == ErrorCode.INTERNAL_ERROR) {
      log.error("Unexpected MVC error", ex);
    }
    ErrorDto error = ErrorDtos.of(clock, statusCode.value(), code, message, path(request), null);
    // Allow для 405 и Accept для 415 выставил базовый класс — сохраняем их
    return ResponseEntity.status(statusCode)
        .headers(headers)
        .contentType(MediaType.APPLICATION_JSON)
        .body(error);
  }

  private static String fieldName(MessageSourceResolvable error, String parameterName) {
    return error instanceof FieldError fieldError ? fieldError.getField() : parameterName;
  }

  private ResponseEntity<ErrorDto> build(
      ErrorCode code, String message, Object request, List<FieldErrorDto> fieldErrors) {
    return ResponseEntity.status(code.getStatus())
        .contentType(MediaType.APPLICATION_JSON)
        .body(errorDto(code, message, request, fieldErrors));
  }

  private ResponseEntity<Object> validationFailed(Object request, List<FieldErrorDto> fieldErrors) {
    ErrorCode code = ErrorCode.VALIDATION_FAILED;
    return ResponseEntity.status(code.getStatus())
        .contentType(MediaType.APPLICATION_JSON)
        .body(errorDto(code, "Validation failed", request, fieldErrors));
  }

  private ErrorDto errorDto(
      ErrorCode code, String message, Object request, List<FieldErrorDto> fieldErrors) {
    return ErrorDtos.of(clock, code, message, path(request), fieldErrors);
  }

  private static String path(Object request) {
    if (request instanceof HttpServletRequest servletRequest) {
      return servletRequest.getRequestURI();
    }
    if (request instanceof NativeWebRequest webRequest) {
      HttpServletRequest servletRequest = webRequest.getNativeRequest(HttpServletRequest.class);
      return servletRequest != null ? servletRequest.getRequestURI() : null;
    }
    return null;
  }
}
