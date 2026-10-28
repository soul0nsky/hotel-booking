package ru.mifi.hotelbooking.hotel.mapper;

import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;
import ru.mifi.hotelbooking.hotel.dto.RoomPatchRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomResponse;
import ru.mifi.hotelbooking.hotel.entity.Room;

@Mapper(componentModel = "spring")
public interface RoomMapper {

  @Mapping(target = "hotelId", source = "hotel.id")
  RoomResponse toResponse(Room room);

  @Mapping(target = "id", ignore = true)
  @Mapping(target = "hotel", ignore = true)
  @Mapping(target = "timesBooked", ignore = true)
  @Mapping(target = "available", source = "available", defaultValue = "true")
  Room toEntity(RoomRequest request);

  @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
  @Mapping(target = "id", ignore = true)
  @Mapping(target = "hotel", ignore = true)
  @Mapping(target = "timesBooked", ignore = true)
  void update(RoomPatchRequest request, @MappingTarget Room room);
}
