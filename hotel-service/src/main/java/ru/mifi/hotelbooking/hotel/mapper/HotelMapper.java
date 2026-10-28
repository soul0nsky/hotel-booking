package ru.mifi.hotelbooking.hotel.mapper;

import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;
import ru.mifi.hotelbooking.hotel.dto.HotelPatchRequest;
import ru.mifi.hotelbooking.hotel.dto.HotelRequest;
import ru.mifi.hotelbooking.hotel.dto.HotelResponse;
import ru.mifi.hotelbooking.hotel.entity.Hotel;

@Mapper(componentModel = "spring")
public interface HotelMapper {

  HotelResponse toResponse(Hotel hotel);

  @Mapping(target = "id", ignore = true)
  @Mapping(target = "createdAt", ignore = true)
  Hotel toEntity(HotelRequest request);

  @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
  @Mapping(target = "id", ignore = true)
  @Mapping(target = "createdAt", ignore = true)
  void update(HotelPatchRequest request, @MappingTarget Hotel hotel);
}
