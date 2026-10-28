package ru.mifi.hotelbooking.hotel.exception;

public class ConflictException extends DomainException {

  private ConflictException(ErrorCode code, String message) {
    super(code, message);
  }

  public static ConflictException roomNumberTaken(Long hotelId, String number) {
    return new ConflictException(
        ErrorCode.ROOM_NUMBER_TAKEN,
        "Room number " + number + " already exists in hotel " + hotelId);
  }

  public static ConflictException hotelHasActiveReservations(Long hotelId) {
    return new ConflictException(
        ErrorCode.HOTEL_HAS_ACTIVE_RESERVATIONS, "Hotel " + hotelId + " has active reservations");
  }

  public static ConflictException roomHasActiveReservations(Long roomId) {
    return new ConflictException(
        ErrorCode.ROOM_HAS_ACTIVE_RESERVATIONS, "Room " + roomId + " has active reservations");
  }
}
