package ru.mifi.hotelbooking.hotel.service;

import java.util.List;
import org.springframework.data.domain.Pageable;
import ru.mifi.hotelbooking.hotel.dto.PageResponse;
import ru.mifi.hotelbooking.hotel.dto.RoomPatchRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomResponse;
import ru.mifi.hotelbooking.hotel.dto.RoomSearchCriteria;

public interface RoomService {

  RoomResponse create(RoomRequest request);

  PageResponse<RoomResponse> findAll(RoomSearchCriteria criteria, Pageable pageable);

  List<RoomResponse> recommend(RoomSearchCriteria criteria, int limit);

  RoomResponse findById(Long id);

  RoomResponse update(Long id, RoomPatchRequest request);

  void delete(Long id);
}
