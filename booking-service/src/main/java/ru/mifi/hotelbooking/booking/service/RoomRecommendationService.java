package ru.mifi.hotelbooking.booking.service;

import java.util.List;
import ru.mifi.hotelbooking.booking.client.dto.RecommendQuery;
import ru.mifi.hotelbooking.booking.client.dto.RoomResponse;

/** Рекомендации номеров — прокси Hotel {@code /api/rooms/recommend} (порядок подбора — ADR-007). */
public interface RoomRecommendationService {

  /** Порядок Hotel ({@code times_booked ASC, id ASC}) сохраняется. */
  List<RoomResponse> recommend(RecommendQuery query);
}
