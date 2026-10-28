package ru.mifi.hotelbooking.booking.exception;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.data.mapping.PropertyReferenceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Все ошибки контроллеров и сервисов → {@link ErrorDto}. Стандартные исключения Spring MVC (405,
 * 415, битый JSON, неизвестный путь) проходят через {@link #handleExceptionInternal}, поэтому общий
 * обработчик {@code Exception} не превращает их в 500.
 */
@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  public static final String TRACE_ID_MDC_KEY = "traceId";

  private final Clock clock;

  @ExceptionHandler(DomainException.class)
  public ResponseEntity<ErrorDto> handleDomain(DomainException ex, HttpServletRequest request) {
    return respond(ex.getCode(), ex.getMessage(), request.getRequestURI(), ex.getFieldErrors());
  }

  /** Breaker {@code hotel} открыт: Hotel не вызывался, для клиента это тот же 503 (ADR-005). */
  @ExceptionHandler(CallNotPermittedException.class)
  public ResponseEntity<ErrorDto> handleCallNotPermitted(
      CallNotPermittedException ex, HttpServletRequest request) {
    return respond(
        ErrorCode.HOTEL_UNAVAILABLE, "Hotel service is unavailable", request.getRequestURI(), null);
  }

  @ExceptionHandler(ConstraintViolationException.class)
  public ResponseEntity<ErrorDto> handleConstraintViolation(
      ConstraintViolationException ex, HttpServletRequest request) {
    List<FieldErrorDto> fieldErrors =
        ex.getConstraintViolations().stream()
            .map(v -> new FieldErrorDto(v.getPropertyPath().toString(), v.getMessage()))
            .toList();
    return respond(
        ErrorCode.VALIDATION_FAILED, "Validation failed", request.getRequestURI(), fieldErrors);
  }

  /** Сортировка по полю, которого нет в сущности (если белый список его пропустил). */
  @ExceptionHandler(PropertyReferenceException.class)
  public ResponseEntity<ErrorDto> handlePropertyReference(
      PropertyReferenceException ex, HttpServletRequest request) {
    return respond(
        ErrorCode.BAD_REQUEST,
        "Unknown property '" + ex.getPropertyName() + "'",
        request.getRequestURI(),
        null);
  }

  /**
   * {@code @PreAuthorize} отказал аутентифицированному пользователю → 403. Аноним уходит дальше в
   * {@code ExceptionTranslationFilter}: ему положен 401 от entry point, а не 403.
   */
  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<ErrorDto> handleAccessDenied(
      AccessDeniedException ex, HttpServletRequest request) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || authentication instanceof AnonymousAuthenticationToken) {
      throw ex;
    }
    return respond(ErrorCode.FORBIDDEN, "Access denied", request.getRequestURI(), null);
  }

  /** 401 формирует {@code AuthenticationEntryPoint}: пробрасываем, чтобы не попасть в 500. */
  @ExceptionHandler(AuthenticationException.class)
  public void handleAuthentication(AuthenticationException ex) {
    throw ex;
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ErrorDto> handleUnexpected(Exception ex, HttpServletRequest request) {
    log.error("Unexpected error on {} {}", request.getMethod(), request.getRequestURI(), ex);
    return respond(ErrorCode.INTERNAL_ERROR, "Unexpected error", request.getRequestURI(), null);
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldErrorDto> fieldErrors =
        ex.getBindingResult().getAllErrors().stream()
            .map(GlobalExceptionHandler::toFieldError)
            .toList();
    return validationFailed(headers, request, fieldErrors);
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
                                    result.getMethodParameter().getParameterName(),
                                    error.getDefaultMessage())))
            .toList();
    return validationFailed(headers, request, fieldErrors);
  }

  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception ex,
      @Nullable Object body,
      HttpHeaders headers,
      HttpStatusCode statusCode,
      WebRequest request) {
    ErrorCode code = codeFor(statusCode);
    String message =
        code == ErrorCode.INTERNAL_ERROR ? "Unexpected error" : messageFor(body, statusCode);
    if (code == ErrorCode.INTERNAL_ERROR) {
      log.error("Unexpected MVC error on {}", pathOf(request), ex);
    }
    ErrorDto error = errorDto(statusCode.value(), code, message, pathOf(request), null);
    return ResponseEntity.status(statusCode).headers(headers).body(error);
  }

  private ResponseEntity<Object> validationFailed(
      HttpHeaders headers, WebRequest request, List<FieldErrorDto> fieldErrors) {
    ErrorCode code = ErrorCode.VALIDATION_FAILED;
    ErrorDto error =
        errorDto(code.status().value(), code, "Validation failed", pathOf(request), fieldErrors);
    return ResponseEntity.status(code.status()).headers(headers).body(error);
  }

  private ResponseEntity<ErrorDto> respond(
      ErrorCode code, String message, String path, List<FieldErrorDto> fieldErrors) {
    return ResponseEntity.status(code.status())
        .body(errorDto(code.status().value(), code, message, path, fieldErrors));
  }

  private ErrorDto errorDto(
      int status, ErrorCode code, String message, String path, List<FieldErrorDto> fieldErrors) {
    return new ErrorDto(
        clock.instant(),
        status,
        code.name(),
        message,
        path,
        MDC.get(TRACE_ID_MDC_KEY),
        fieldErrors);
  }

  private static ErrorCode codeFor(HttpStatusCode statusCode) {
    return switch (statusCode.value()) {
      case 404 -> ErrorCode.NOT_FOUND;
      case 405 -> ErrorCode.METHOD_NOT_ALLOWED;
      case 415 -> ErrorCode.UNSUPPORTED_MEDIA_TYPE;
      default -> statusCode.is4xxClientError() ? ErrorCode.BAD_REQUEST : ErrorCode.INTERNAL_ERROR;
    };
  }

  private static String messageFor(@Nullable Object body, HttpStatusCode statusCode) {
    if (body instanceof ProblemDetail problem && problem.getDetail() != null) {
      return problem.getDetail();
    }
    HttpStatus status = HttpStatus.resolve(statusCode.value());
    return status != null ? status.getReasonPhrase() : "Request failed";
  }

  private static FieldErrorDto toFieldError(ObjectError error) {
    String field =
        error instanceof FieldError fieldError ? fieldError.getField() : error.getObjectName();
    return new FieldErrorDto(field, error.getDefaultMessage());
  }

  private static String pathOf(WebRequest request) {
    return request instanceof ServletWebRequest servletRequest
        ? servletRequest.getRequest().getRequestURI()
        : null;
  }
}
