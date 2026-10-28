package ru.mifi.hotelbooking.booking.service.impl;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import ru.mifi.hotelbooking.booking.client.HotelClientAdapter;
import ru.mifi.hotelbooking.booking.client.dto.RecommendQuery;
import ru.mifi.hotelbooking.booking.client.dto.RoomResponse;
import ru.mifi.hotelbooking.booking.service.RoomRecommendationService;

@Service
@RequiredArgsConstructor
public class RoomRecommendationServiceImpl implements RoomRecommendationService {

  private final HotelClientAdapter hotelClientAdapter;

  @Override
  public List<RoomResponse> recommend(RecommendQuery query) {
    return hotelClientAdapter.recommend(query);
  }
}
