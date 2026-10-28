package ru.mifi.hotelbooking.booking.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.mifi.hotelbooking.booking.dto.LoginRequest;
import ru.mifi.hotelbooking.booking.dto.TokenResponse;
import ru.mifi.hotelbooking.booking.service.JwtService;
import ru.mifi.hotelbooking.booking.service.SpikeAuthService;

// SPIKE: заменить в фазе 3
@RestController
@RequestMapping("/api/auth")
public class AuthController {

  private final SpikeAuthService authService;
  private final JwtService jwtService;

  public AuthController(SpikeAuthService authService, JwtService jwtService) {
    this.authService = authService;
    this.jwtService = jwtService;
  }

  @PostMapping("/login")
  public ResponseEntity<TokenResponse> login(@RequestBody LoginRequest request) {
    return authService
        .login(request.username(), request.password())
        .map(
            token -> ResponseEntity.ok(new TokenResponse(token, "Bearer", jwtService.ttlSeconds())))
        .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
  }
}
