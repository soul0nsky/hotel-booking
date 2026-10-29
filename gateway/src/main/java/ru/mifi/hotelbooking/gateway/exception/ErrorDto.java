package ru.mifi.hotelbooking.gateway.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/** Единый формат ошибки (описан в README, §Эндпойнты); у каждого модуля своя копия (ADR-006). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorDto(
    Instant timestamp,
    int status,
    String error,
    String message,
    String path,
    String traceId,
    List<FieldErrorDto> fieldErrors) {}
