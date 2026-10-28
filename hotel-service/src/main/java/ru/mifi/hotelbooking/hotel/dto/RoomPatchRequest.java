package ru.mifi.hotelbooking.hotel.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** null — поле не меняется; hotelId и timesBooked через PATCH не меняются. */
public record RoomPatchRequest(
    @Size(max = 20) @Pattern(regexp = ".*\\S.*") String number,
    @Min(1) @Max(10) Integer capacity,
    @DecimalMin(value = "0.01") @Digits(integer = 8, fraction = 2) BigDecimal pricePerNight,
    Boolean available) {}
