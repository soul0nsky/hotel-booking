package ru.mifi.hotelbooking.booking.exception;

/**
 * 409 от Hotel: бизнес-отказ («номер занят», «выведен», «резервация снята»), а не сбой — не
 * ретраится и не открывает breaker. Код ответа клиенту — код Hotel.
 */
public class RoomConflictException extends ConflictException {

  public RoomConflictException(ErrorCode code, String message) {
    super(code, message);
  }
}
