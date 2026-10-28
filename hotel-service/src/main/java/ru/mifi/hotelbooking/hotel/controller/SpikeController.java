package ru.mifi.hotelbooking.hotel.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// SPIKE: ping-и нужны тестам Gateway (T-004); удалить вместе с ними
@RestController
public class SpikeController {

  @GetMapping("/api/hotels/ping")
  public String ping() {
    return "hotel-service";
  }

  @GetMapping("/api/hotels/admin-ping")
  @PreAuthorize("hasRole('ADMIN')")
  public String adminPing() {
    return "hotel-service admin";
  }
}
