package ru.mifi.hotelbooking.booking.service.impl;

import java.time.Clock;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import ru.mifi.hotelbooking.booking.config.ReaperProperties;
import ru.mifi.hotelbooking.booking.entity.Booking;

/**
 * Восстановление после сбоя посреди саги (ADR-004): процесс мог упасть между шагами, release мог не
 * дойти до Hotel. Работает и при нескольких инстансах Booking: переходы условные, release
 * идемпотентен.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BookingReaper {

  private final BookingSteps bookingSteps;
  private final ReservationReleaser reservationReleaser;
  private final ReaperProperties properties;
  private final Clock clock;

  /**
   * Сначала добор release, затем отмена зависших: release, не прошедший у только что отменённой
   * брони, повторится в следующем проходе, а не сразу же — Hotel дают время восстановиться.
   */
  @Scheduled(
      fixedDelayString = "${booking.reaper.interval:30s}",
      initialDelayString = "${booking.reaper.interval:30s}")
  public void reap() {
    releaseCancelled();
    cancelStalePending();
  }

  private void releaseCancelled() {
    for (Booking booking : bookingSteps.findUnreleasedCancelled()) {
      BookingMdc.put(booking);
      try {
        log.info(
            "booking {} CANCELLED with unreleased room={}, reaper retries release",
            booking.getId(),
            booking.getRoomId());
        reservationReleaser.release(booking.getId(), booking.getRoomId());
      } finally {
        BookingMdc.clear();
      }
    }
  }

  private void cancelStalePending() {
    Instant updatedBefore = clock.instant().minus(properties.pendingTimeout());
    for (Booking booking : bookingSteps.findStalePending(updatedBefore)) {
      BookingMdc.put(booking);
      try {
        // room_id не мог смениться: смена номера обновляет updated_at, и переход не пройдёт
        if (bookingSteps.cancelStalePending(booking.getId(), updatedBefore)) {
          log.info(
              "booking {} PENDING -> CANCELLED reason=stuck since {} (reaper)",
              booking.getId(),
              booking.getUpdatedAt());
          reservationReleaser.release(booking.getId(), booking.getRoomId());
        }
      } finally {
        BookingMdc.clear();
      }
    }
  }
}
