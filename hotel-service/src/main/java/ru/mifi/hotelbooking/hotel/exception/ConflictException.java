package ru.mifi.hotelbooking.hotel.exception;

import java.time.LocalDate;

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

  public static ConflictException roomAlreadyBooked(
      Long roomId, LocalDate startDate, LocalDate endDate) {
    return new ConflictException(
        ErrorCode.ROOM_ALREADY_BOOKED,
        "Room " + roomId + " is already booked for " + startDate + ".." + endDate);
  }

  // ключ попытки принадлежит другой брони или другому номеру — не раскрываем чью
  public static ConflictException foreignReservation(Long roomId, String requestId) {
    return new ConflictException(
        ErrorCode.ROOM_ALREADY_BOOKED,
        "Reservation " + requestId + " does not belong to this booking and room " + roomId);
  }

  public static ConflictException roomUnavailable(Long roomId) {
    return new ConflictException(
        ErrorCode.ROOM_UNAVAILABLE, "Room " + roomId + " is not available for booking");
  }

  public static ConflictException reservationReleased(String requestId) {
    return new ConflictException(
        ErrorCode.RESERVATION_RELEASED, "Reservation " + requestId + " has already been released");
  }
}
