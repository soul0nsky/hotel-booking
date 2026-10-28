package ru.mifi.hotelbooking.hotel.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** null — поле не меняется; пустая или пробельная строка — 400. */
public record HotelPatchRequest(
    @Size(max = 200) @Pattern(regexp = ".*\\S.*") String name,
    @Size(max = 500) @Pattern(regexp = ".*\\S.*") String address,
    @Size(max = 100) @Pattern(regexp = ".*\\S.*") String city) {}
