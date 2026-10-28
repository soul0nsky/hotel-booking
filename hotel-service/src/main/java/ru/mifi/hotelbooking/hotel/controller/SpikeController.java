package ru.mifi.hotelbooking.hotel.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

// SPIKE: удалить в фазе 3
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

  @PostMapping("/api/rooms/{id}/release")
  public String release(@PathVariable long id) {
    return "internal";
  }
}
