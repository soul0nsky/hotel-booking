package ru.mifi.hotelbooking.hotel.controller;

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

  @PostMapping("/api/rooms/{id}/release")
  public String release(@PathVariable long id) {
    return "internal";
  }
}
