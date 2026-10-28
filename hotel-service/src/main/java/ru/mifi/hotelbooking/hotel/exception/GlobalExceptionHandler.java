package ru.mifi.hotelbooking.hotel.exception;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.TypeMismatchException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.lang.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Все ошибки MVC и домена — в {@link ErrorDto}. Наследование от {@link
 * ResponseEntityExceptionHandler} гарантирует, что стандартные исключения Spring (405, 415, битый
 * JSON, нет параметра) не дойдут до обработчика {@code Exception} и не станут 500.
 */
@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  private static final String TRACE_ID_KEY = "traceId";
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
    ResponseEntity<ErrorDto> response =
        build(ErrorCode.ROOM_BUSY, "Room is busy, retry later", request, null);
    return ResponseEntity.status(response.getStatusCode())
        .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
        .contentType(MediaType.APPLICATION_JSON)
        .body(response.getBody());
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
    return build(ErrorCode.INTERNAL_ERROR, "Unexpected error", request, null);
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
    return toObject(build(ErrorCode.VALIDATION_FAILED, "Validation failed", request, fieldErrors));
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
    return toObject(build(ErrorCode.VALIDATION_FAILED, "Validation failed", request, fieldErrors));
  }

  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception ex,
      @Nullable Object body,
      HttpHeaders headers,
      HttpStatusCode statusCode,
      WebRequest request) {
    ErrorCode code = codeFor(ex, statusCode);
    String message = code == ErrorCode.INTERNAL_ERROR ? "Unexpected error" : messageFor(ex, code);
    if (code == ErrorCode.INTERNAL_ERROR) {
      log.error("Unexpected MVC error", ex);
    }
    ErrorDto error = errorDto(code, statusCode.value(), message, path(request), null);
    // Allow для 405 и Accept для 415 выставил базовый класс — сохраняем их
    return ResponseEntity.status(statusCode)
        .headers(headers)
        .contentType(MediaType.APPLICATION_JSON)
        .body(error);
  }

  private static ErrorCode codeFor(Exception ex, HttpStatusCode statusCode) {
    if (ex instanceof HttpRequestMethodNotSupportedException) {
      return ErrorCode.METHOD_NOT_ALLOWED;
    }
    if (ex instanceof HttpMediaTypeNotSupportedException) {
      return ErrorCode.UNSUPPORTED_MEDIA_TYPE;
    }
    if (statusCode.value() == HttpStatus.NOT_FOUND.value()) {
      return ErrorCode.NOT_FOUND;
    }
    if (statusCode.is5xxServerError()) {
      return ErrorCode.INTERNAL_ERROR;
    }
    // прочие 4xx Spring MVC (битый JSON, неверный тип, нет параметра, 406) — ошибка клиента
    return ErrorCode.BAD_REQUEST;
  }

  private static String messageFor(Exception ex, ErrorCode code) {
    return switch (code) {
      case NOT_FOUND ->
          ex instanceof NoResourceFoundException noResource
              ? "No endpoint " + noResource.getHttpMethod() + " /" + noResource.getResourcePath()
              : "Not found";
      case METHOD_NOT_ALLOWED ->
          "Method " + ((HttpRequestMethodNotSupportedException) ex).getMethod() + " not allowed";
      case UNSUPPORTED_MEDIA_TYPE -> "Content type must be application/json";
      default -> badRequestMessage(ex);
    };
  }

  // текст исключений Jackson раскрывает классы и позиции парсера — наружу только безопасная суть
  private static String badRequestMessage(Exception ex) {
    if (ex instanceof HttpMessageNotReadableException) {
      return "Malformed request body";
    }
    if (ex instanceof TypeMismatchException mismatch) {
      return "Invalid value for parameter " + mismatch.getPropertyName();
    }
    if (ex instanceof MissingServletRequestParameterException missing) {
      return "Required parameter " + missing.getParameterName() + " is missing";
    }
    return "Bad request";
  }

  private static String fieldName(MessageSourceResolvable error, String parameterName) {
    return error instanceof FieldError fieldError ? fieldError.getField() : parameterName;
  }

  private ResponseEntity<ErrorDto> build(
      ErrorCode code, String message, Object request, List<FieldErrorDto> fieldErrors) {
    ErrorDto error = errorDto(code, code.getStatus().value(), message, path(request), fieldErrors);
    return ResponseEntity.status(code.getStatus())
        .contentType(MediaType.APPLICATION_JSON)
        .body(error);
  }

  private ErrorDto errorDto(
      ErrorCode code, int status, String message, String path, List<FieldErrorDto> fieldErrors) {
    return new ErrorDto(
        clock.instant(), status, code.name(), message, path, MDC.get(TRACE_ID_KEY), fieldErrors);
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

  @SuppressWarnings({"unchecked", "rawtypes"})
  private static ResponseEntity<Object> toObject(ResponseEntity<ErrorDto> response) {
    return (ResponseEntity) response;
  }
}
