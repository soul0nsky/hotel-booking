package ru.mifi.hotelbooking.booking.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// SPIKE: удалить в фазе 3
@RestController
public class SpikeController {

  @GetMapping("/api/bookings/ping")
  public String ping() {
    return "booking-service";
  }
}
