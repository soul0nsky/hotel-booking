package ru.mifi.hotelbooking.hotel.exception;

/**
 * Некорректный запрос, который не выразить аннотацией Bean Validation (даты в query, сортировка).
 */
public class BadRequestException extends DomainException {

  public BadRequestException(String message) {
    super(ErrorCode.BAD_REQUEST, message);
  }
}
