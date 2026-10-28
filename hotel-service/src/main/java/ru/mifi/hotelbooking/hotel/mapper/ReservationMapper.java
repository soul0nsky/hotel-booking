package ru.mifi.hotelbooking.hotel.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import ru.mifi.hotelbooking.hotel.dto.ReservationResponse;
import ru.mifi.hotelbooking.hotel.entity.RoomReservation;

@Mapper(componentModel = "spring")
public interface ReservationMapper {

  @Mapping(target = "reservationId", source = "id")
  @Mapping(target = "roomId", source = "room.id")
  ReservationResponse toResponse(RoomReservation reservation);
}
