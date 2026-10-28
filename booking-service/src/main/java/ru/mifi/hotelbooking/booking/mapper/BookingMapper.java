package ru.mifi.hotelbooking.booking.mapper;

import org.mapstruct.Mapper;
import ru.mifi.hotelbooking.booking.dto.BookingResponse;
import ru.mifi.hotelbooking.booking.entity.Booking;

@Mapper(componentModel = "spring")
public interface BookingMapper {

  BookingResponse toResponse(Booking booking);
}
