package ru.mifi.hotelbooking.hotel.service;

import ru.mifi.hotelbooking.hotel.dto.ConfirmAvailabilityRequest;
import ru.mifi.hotelbooking.hotel.dto.ReleaseRequest;
import ru.mifi.hotelbooking.hotel.dto.ReservationResponse;

/** Шаги саги на стороне Hotel (ADR-004): временная блокировка номера на даты и её снятие. */
public interface ReservationService {

  ReservationResponse confirmAvailability(Long roomId, ConfirmAvailabilityRequest request);

  ReservationResponse release(Long roomId, ReleaseRequest request);
}
