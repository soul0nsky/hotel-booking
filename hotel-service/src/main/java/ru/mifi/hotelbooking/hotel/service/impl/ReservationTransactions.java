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
 * Транзакции confirm и release (docs/saga.md §«Блокировки в Hotel»). Отдельный бин, чтобы {@link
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
  // его резервацию «чужой» (ADR-004)
  @Transactional
  public ReservationResponse confirm(Long roomId, ConfirmAvailabilityRequest request) {
    Room room = lockRoom(roomId);
    var existing = reservationRepository.findByRequestId(request.requestId());
    if (existing.isPresent()) {
      return repeatedConfirm(roomId, request.bookingId(), existing.get());
    }
    rejectIfNotBookable(room, request);
    return reservationMapper.toResponse(createActive(room, request));
  }

  @Transactional
  public ReservationResponse release(Long roomId, ReleaseRequest request) {
    Room room = lockRoom(roomId);
    var existing = reservationRepository.findByRequestId(request.requestId());
    if (existing.isEmpty()) {
      return insertTombstone(room, request);
    }
    return releaseActive(room, existing.get(), request);
  }

  private void rejectIfNotBookable(Room room, ConfirmAvailabilityRequest request) {
    Long roomId = room.getId();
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
  }

  private RoomReservation createActive(Room room, ConfirmAvailabilityRequest request) {
    RoomReservation reservation = newReservation(room, request.bookingId(), request.requestId());
    reservation.setStartDate(request.startDate());
    reservation.setEndDate(request.endDate());
    reservation.setStatus(ReservationStatus.ACTIVE);
    reservationRepository.saveAndFlush(reservation);
    room.setTimesBooked(room.getTimesBooked() + 1);
    log.info(
        "confirm room {} booking {} request {}: ACTIVE reservation {} created, timesBooked {}",
        room.getId(),
        request.bookingId(),
        request.requestId(),
        reservation.getId(),
        room.getTimesBooked());
    return reservation;
  }

  private ReservationResponse releaseActive(
      Room room, RoomReservation reservation, ReleaseRequest request) {
    rejectIfForeign("release", reservation, room.getId(), request.bookingId());
    if (reservation.getStatus() == ReservationStatus.RELEASED) {
      log.info(
          "release room {} booking {} request {}: already RELEASED, no changes",
          room.getId(),
          request.bookingId(),
          request.requestId());
      return reservationMapper.toResponse(reservation);
    }
    reservation.setStatus(ReservationStatus.RELEASED);
    reservation.setReleasedAt(clock.instant());
    room.setTimesBooked(Math.max(0, room.getTimesBooked() - 1));
    log.info(
        "release room {} booking {} request {}: ACTIVE -> RELEASED, timesBooked {}",
        room.getId(),
        request.bookingId(),
        request.requestId(),
        room.getTimesBooked());
    return reservationMapper.toResponse(reservation);
  }

  private ReservationResponse repeatedConfirm(
      Long roomId, Long bookingId, RoomReservation reservation) {
    rejectIfForeign("confirm", reservation, roomId, bookingId);
    if (reservation.getStatus() == ReservationStatus.RELEASED) {
      log.info(
          "confirm room {} booking {} request {}: RESERVATION_RELEASED, late confirm",
          roomId,
          bookingId,
          reservation.getRequestId());
      throw ConflictException.reservationReleased(reservation.getRequestId());
    }
    log.info(
        "confirm room {} booking {} request {}: repeat of ACTIVE reservation {}, no changes",
        roomId,
        bookingId,
        reservation.getRequestId(),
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

  // ключ "<bookingId>:<roomId>" строит Booking, сверка — вторая линия защиты
  private static void rejectIfForeign(
      String step, RoomReservation reservation, Long roomId, Long bookingId) {
    if (reservation.getBookingId().equals(bookingId)
        && reservation.getRoom().getId().equals(roomId)) {
      return;
    }
    log.info(
        "{} room {} booking {} request {}: ROOM_ALREADY_BOOKED, key of another booking",
        step,
        roomId,
        bookingId,
        reservation.getRequestId());
    throw ConflictException.foreignReservation(roomId, reservation.getRequestId());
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
