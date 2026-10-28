package ru.mifi.hotelbooking.booking.exception;

public class ConflictException extends DomainException {

  public ConflictException(ErrorCode code, String message) {
    super(code, message);
  }

  public static ConflictException usernameTaken(String username) {
    return new ConflictException(
        ErrorCode.USERNAME_TAKEN, "Username '" + username + "' is already taken");
  }

  public static ConflictException userHasBookings(Long id) {
    return new ConflictException(
        ErrorCode.USER_HAS_BOOKINGS, "User " + id + " has bookings and cannot be deleted");
  }
}
