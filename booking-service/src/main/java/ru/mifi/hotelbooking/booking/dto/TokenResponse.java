package ru.mifi.hotelbooking.booking.dto;

public record TokenResponse(String accessToken, String tokenType, long expiresIn) {}
