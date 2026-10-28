package ru.mifi.hotelbooking.hotel.exception;

public class NotFoundException extends DomainException {

  private NotFoundException(ErrorCode code, String message) {
    super(code, message);
  }

  public static NotFoundException hotel(Long id) {
    return new NotFoundException(ErrorCode.HOTEL_NOT_FOUND, "Hotel " + id + " not found");
  }

  public static NotFoundException room(Long id) {
    return new NotFoundException(ErrorCode.ROOM_NOT_FOUND, "Room " + id + " not found");
  }
}
