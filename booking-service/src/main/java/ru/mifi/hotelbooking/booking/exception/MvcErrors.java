package ru.mifi.hotelbooking.booking.exception;

import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Код и безопасный текст ошибки для стандартных исключений Spring MVC. */
final class MvcErrors {

  private MvcErrors() {}

  static ErrorCode codeFor(Exception ex, HttpStatusCode statusCode) {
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

  static String messageFor(Exception ex, ErrorCode code) {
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
}
