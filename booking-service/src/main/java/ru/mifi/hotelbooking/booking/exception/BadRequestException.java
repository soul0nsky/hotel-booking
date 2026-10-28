package ru.mifi.hotelbooking.booking.exception;

public class BadRequestException extends DomainException {

  public BadRequestException(String message) {
    super(ErrorCode.BAD_REQUEST, message);
  }
}
