package ru.mifi.hotelbooking.hotel.service;

import org.springframework.data.domain.Pageable;
import ru.mifi.hotelbooking.hotel.dto.HotelPatchRequest;
import ru.mifi.hotelbooking.hotel.dto.HotelRequest;
import ru.mifi.hotelbooking.hotel.dto.HotelResponse;
import ru.mifi.hotelbooking.hotel.dto.PageResponse;

public interface HotelService {

  HotelResponse create(HotelRequest request);

  PageResponse<HotelResponse> findAll(String city, String name, Pageable pageable);

  HotelResponse findById(Long id);

  HotelResponse update(Long id, HotelPatchRequest request);

  void delete(Long id);
}
