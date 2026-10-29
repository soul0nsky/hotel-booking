package ru.mifi.hotelbooking.booking.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/** Единое тело ошибки всех эндпойнтов (README §«Эндпойнты»). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorDto(
    Instant timestamp,
    int status,
    String error,
    String message,
    String path,
    String traceId,
    List<FieldErrorDto> fieldErrors) {}
