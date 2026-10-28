package ru.mifi.hotelbooking.booking.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import ru.mifi.hotelbooking.booking.dto.CreateUserRequest;
import ru.mifi.hotelbooking.booking.dto.UserResponse;
import ru.mifi.hotelbooking.booking.entity.User;

@Mapper(componentModel = "spring")
public interface UserMapper {

  UserResponse toResponse(User user);

  /** Пароль не копируется: в сущность попадает только хэш, его ставит сервис. */
  @Mapping(target = "id", ignore = true)
  @Mapping(target = "password", ignore = true)
  @Mapping(target = "createdAt", ignore = true)
  User toEntity(CreateUserRequest request);
}
