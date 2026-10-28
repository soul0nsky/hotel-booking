package ru.mifi.hotelbooking.hotel.service.impl;

import java.time.Clock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.mifi.hotelbooking.hotel.dto.ConfirmAvailabilityRequest;
import ru.mifi.hotelbooking.hotel.dto.ReleaseRequest;
import ru.mifi.hotelbooking.hotel.dto.ReservationResponse;
import ru.mifi.hotelbooking.hotel.entity.ReservationStatus;
import ru.mifi.hotelbooking.hotel.entity.Room;
import ru.mifi.hotelbooking.hotel.entity.RoomReservation;
import ru.mifi.hotelbooking.hotel.exception.ConflictException;
import ru.mifi.hotelbooking.hotel.exception.NotFoundException;
import ru.mifi.hotelbooking.hotel.mapper.ReservationMapper;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;

/**
 * Транзакции confirm и release (api-hotel.md §INTERNAL). Отдельный бин, чтобы {@link
 * ReservationServiceImpl} ловил нарушение UNIQUE снаружи транзакции и перечитывал в новой: после
 * ошибки flush текущая помечена rollback-only.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class ReservationTransactions {

  private final RoomRepository roomRepository;
  private final RoomReservationRepository reservationRepository;
  private final ReservationMapper reservationMapper;
  private final Clock clock;

  // всё под блокировкой строки номера: повтор того же ключа ждёт первый вызов, а не видит
  // его резервацию «чужой» (ADR-004, ревью B)
  @Transactional
  public ReservationResponse confirm(Long roomId, ConfirmAvailabilityRequest request) {
    Room room = lockRoom(roomId);
    var existing = reservationRepository.findByRequestId(request.requestId());
    if (existing.isPresent()) {
      return repeatedConfirm(roomId, request.bookingId(), existing.get());
    }
    if (!room.getAvailable()) {
      log.info(
          "confirm room {} booking {} request {}: ROOM_UNAVAILABLE",
          roomId,
          request.bookingId(),
          request.requestId());
      throw ConflictException.roomUnavailable(roomId);
    }
    if (reservationRepository.existsActiveOverlap(roomId, request.startDate(), request.endDate())) {
      log.info(
          "confirm room {} booking {} request {}: ROOM_ALREADY_BOOKED for {}..{}",
          roomId,
          request.bookingId(),
          request.requestId(),
          request.startDate(),
          request.endDate());
      throw ConflictException.roomAlreadyBooked(roomId, request.startDate(), request.endDate());
    }
    RoomReservation reservation = newReservation(room, request.bookingId(), request.requestId());
    reservation.setStartDate(request.startDate());
    reservation.setEndDate(request.endDate());
    reservation.setStatus(ReservationStatus.ACTIVE);
    reservationRepository.saveAndFlush(reservation);
    room.setTimesBooked(room.getTimesBooked() + 1);
    log.info(
        "confirm room {} booking {} request {}: ACTIVE reservation {} created, timesBooked {}",
        roomId,
        request.bookingId(),
        request.requestId(),
        reservation.getId(),
        room.getTimesBooked());
    return reservationMapper.toResponse(reservation);
  }

  @Transactional
  public ReservationResponse release(Long roomId, ReleaseRequest request) {
    Room room = lockRoom(roomId);
    var existing = reservationRepository.findByRequestId(request.requestId());
    if (existing.isEmpty()) {
      return insertTombstone(room, request);
    }
    RoomReservation reservation = existing.get();
    if (isForeign(reservation, roomId, request.bookingId())) {
      log.info(
          "release room {} booking {} request {}: ROOM_ALREADY_BOOKED, key of another booking",
          roomId,
          request.bookingId(),
          request.requestId());
      throw ConflictException.foreignReservation(roomId, request.requestId());
    }
    if (reservation.getStatus() == ReservationStatus.RELEASED) {
      log.info(
          "release room {} booking {} request {}: already RELEASED, no changes",
          roomId,
          request.bookingId(),
          request.requestId());
      return reservationMapper.toResponse(reservation);
    }
    reservation.setStatus(ReservationStatus.RELEASED);
    reservation.setReleasedAt(clock.instant());
    room.setTimesBooked(Math.max(0, room.getTimesBooked() - 1));
    log.info(
        "release room {} booking {} request {}: ACTIVE -> RELEASED, timesBooked {}",
        roomId,
        request.bookingId(),
        request.requestId(),
        room.getTimesBooked());
    return reservationMapper.toResponse(reservation);
  }

  private ReservationResponse repeatedConfirm(
      Long roomId, Long bookingId, RoomReservation reservation) {
    String requestId = reservation.getRequestId();
    if (isForeign(reservation, roomId, bookingId)) {
      log.info(
          "confirm room {} booking {} request {}: ROOM_ALREADY_BOOKED, key of another booking",
          roomId,
          bookingId,
          requestId);
      throw ConflictException.foreignReservation(roomId, requestId);
    }
    if (reservation.getStatus() == ReservationStatus.RELEASED) {
      log.info(
          "confirm room {} booking {} request {}: RESERVATION_RELEASED, late confirm",
          roomId,
          bookingId,
          requestId);
      throw ConflictException.reservationReleased(requestId);
    }
    log.info(
        "confirm room {} booking {} request {}: repeat of ACTIVE reservation {}, no changes",
        roomId,
        bookingId,
        requestId,
        reservation.getId());
    return reservationMapper.toResponse(reservation);
  }

  // «надгробие»: confirm, дошедший после release (тайм-аут Booking), увидит RELEASED и не
  // воскресит слот (ADR-004)
  private ReservationResponse insertTombstone(Room room, ReleaseRequest request) {
    RoomReservation tombstone = newReservation(room, request.bookingId(), request.requestId());
    tombstone.setStatus(ReservationStatus.RELEASED);
    tombstone.setReleasedAt(clock.instant());
    reservationRepository.saveAndFlush(tombstone);
    log.info(
        "release room {} booking {} request {}: not found, tombstone {} inserted",
        room.getId(),
        request.bookingId(),
        request.requestId(),
        tombstone.getId());
    return reservationMapper.toResponse(tombstone);
  }

  // ключ "<bookingId>:<roomId>" строит Booking, сверка — вторая линия защиты (ревью C1)
  private static boolean isForeign(RoomReservation reservation, Long roomId, Long bookingId) {
    return !reservation.getBookingId().equals(bookingId)
        || !reservation.getRoom().getId().equals(roomId);
  }

  private RoomReservation newReservation(Room room, Long bookingId, String requestId) {
    RoomReservation reservation = new RoomReservation();
    reservation.setRoom(room);
    reservation.setBookingId(bookingId);
    reservation.setRequestId(requestId);
    return reservation;
  }

  private Room lockRoom(Long roomId) {
    return roomRepository.findLockedById(roomId).orElseThrow(() -> NotFoundException.room(roomId));
  }
}
