package ru.mifi.hotelbooking.booking.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.FeignException;
import java.io.IOException;
import java.net.HttpRetryException;
import java.util.Arrays;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import ru.mifi.hotelbooking.booking.exception.DomainException;
import ru.mifi.hotelbooking.booking.exception.ErrorCode;
import ru.mifi.hotelbooking.booking.exception.HotelClientException;
import ru.mifi.hotelbooking.booking.exception.HotelUnavailableException;
import ru.mifi.hotelbooking.booking.exception.RoomConflictException;

/** Перевод ошибки Feign в доменное исключение по таблице api-booking.md §«Ручной выбор». */
@Slf4j
@Component
@RequiredArgsConstructor
class HotelErrorMapper {

  private static final int NO_STATUS = -1;

  private final ObjectMapper objectMapper;

  /**
   * @param badRequestPassesThrough {@code true} для recommend: 400 Hotel — это 400 клиенту
   *     (параметры пришли от него); для confirm/release 400 — ошибка Booking.
   */
  DomainException map(String operation, FeignException ex, boolean badRequestPassesThrough) {
    int status = statusOf(ex);
    if (status == NO_STATUS || status >= 500) {
      log.warn("hotel {} unavailable: status={} {}", operation, status, ex.getMessage());
      return new HotelUnavailableException("Hotel service is unavailable", ex);
    }
    HotelError error = parse(ex);
    if (status == HttpStatus.CONFLICT.value()) {
      log.info("hotel {} conflict: {}", operation, error.code());
      return new RoomConflictException(conflictCode(error.code()), error.message());
    }
    if (status == HttpStatus.NOT_FOUND.value()
        && ErrorCode.ROOM_NOT_FOUND.name().equals(error.code())) {
      log.info("hotel {} room not found: {}", operation, error.message());
      return new HotelClientException(ErrorCode.ROOM_NOT_FOUND, status, error.message());
    }
    if (status == HttpStatus.BAD_REQUEST.value() && badRequestPassesThrough) {
      return new HotelClientException(ErrorCode.BAD_REQUEST, status, error.message());
    }
    log.error(
        "hotel {} rejected the call, check Booking configuration: status={} code={} message={}",
        operation,
        status,
        error.code(),
        error.message());
    return new HotelClientException(ErrorCode.INTERNAL_ERROR, status, "Unexpected error");
  }

  /**
   * Тайм-аут и обрыв соединения Feign отдаёт как {@code RetryableException} без статуса. Но
   * HttpURLConnection в режиме streaming (POST с телом) на ответ 401 тоже бросает IOException —
   * {@link HttpRetryException} со статусом внутри; без этой проверки 401 ретраился бы как сбой.
   */
  private static int statusOf(FeignException ex) {
    if (ex.status() > 0) {
      return ex.status();
    }
    return ex.getCause() instanceof HttpRetryException retry ? retry.responseCode() : NO_STATUS;
  }

  private HotelError parse(FeignException ex) {
    try {
      JsonNode body = objectMapper.readTree(ex.contentUTF8());
      if (body != null && body.hasNonNull("error")) {
        return new HotelError(body.path("error").asText(), body.path("message").asText(null));
      }
    } catch (IOException | RuntimeException e) {
      log.debug("hotel error body is not an ErrorDto", e);
    }
    return new HotelError(null, "Hotel service responded with status " + ex.status());
  }

  /** Неизвестный код 409 — всё равно конфликт номера; клиенту не отдаём код вне errors.md. */
  private static ErrorCode conflictCode(String hotelCode) {
    return Arrays.stream(ErrorCode.values())
        .filter(code -> code.name().equals(hotelCode))
        .filter(code -> code.status() == HttpStatus.CONFLICT)
        .findFirst()
        .orElse(ErrorCode.ROOM_ALREADY_BOOKED);
  }

  private record HotelError(String code, String message) {}
}
