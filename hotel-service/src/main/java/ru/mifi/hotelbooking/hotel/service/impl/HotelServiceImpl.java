package ru.mifi.hotelbooking.hotel.service.impl;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import ru.mifi.hotelbooking.hotel.dto.HotelPatchRequest;
import ru.mifi.hotelbooking.hotel.dto.HotelRequest;
import ru.mifi.hotelbooking.hotel.dto.HotelResponse;
import ru.mifi.hotelbooking.hotel.dto.PageResponse;
import ru.mifi.hotelbooking.hotel.entity.Hotel;
import ru.mifi.hotelbooking.hotel.entity.ReservationStatus;
import ru.mifi.hotelbooking.hotel.entity.Room;
import ru.mifi.hotelbooking.hotel.exception.ConflictException;
import ru.mifi.hotelbooking.hotel.exception.NotFoundException;
import ru.mifi.hotelbooking.hotel.mapper.HotelMapper;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;
import ru.mifi.hotelbooking.hotel.service.HotelService;

@Slf4j
@Service
@RequiredArgsConstructor
public class HotelServiceImpl implements HotelService {

  static final Set<String> SORTABLE_FIELDS = Set.of("id", "name", "city", "createdAt");

  private final HotelRepository hotelRepository;
  private final RoomRepository roomRepository;
  private final RoomReservationRepository reservationRepository;
  private final HotelMapper hotelMapper;
  private final Clock clock;

  @Override
  @Transactional
  public HotelResponse create(HotelRequest request) {
    Hotel hotel = hotelRepository.save(hotelMapper.toEntity(request));
    log.info("hotel {} created", hotel.getId());
    return hotelMapper.toResponse(hotel);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<HotelResponse> findAll(String city, String name, Pageable pageable) {
    RequestGuards.requireAllowedSort(pageable, SORTABLE_FIELDS);
    return PageResponse.from(
        hotelRepository
            .search(blankToNull(city), escapeLike(blankToNull(name)), pageable)
            .map(hotelMapper::toResponse));
  }

  @Override
  @Transactional(readOnly = true)
  public HotelResponse findById(Long id) {
    return hotelMapper.toResponse(getHotel(id));
  }

  @Override
  @Transactional
  public HotelResponse update(Long id, HotelPatchRequest request) {
    Hotel hotel = getHotel(id);
    hotelMapper.update(request, hotel);
    log.info("hotel {} updated", id);
    return hotelMapper.toResponse(hotel);
  }

  @Override
  @Transactional
  public void delete(Long id) {
    // строка отеля первой: параллельное удаление того же отеля ждёт здесь, а не на номерах
    hotelRepository.findLockedById(id).orElseThrow(() -> NotFoundException.hotel(id));
    // без блокировки параллельный confirm вставил бы резервацию, которую удалит каскад
    List<Room> lockedRooms = roomRepository.findAllLockedByHotelId(id);
    LocalDate today = LocalDate.now(clock);
    if (reservationRepository.existsByRoomHotelIdAndStatusAndEndDateAfter(
        id, ReservationStatus.ACTIVE, today)) {
      log.info("hotel {} delete rejected: active reservations", id);
      throw ConflictException.hotelHasActiveReservations(id);
    }
    hotelRepository.deleteHotelById(id);
    log.info("hotel {} deleted with {} rooms", id, lockedRooms.size());
  }

  private Hotel getHotel(Long id) {
    return hotelRepository.findById(id).orElseThrow(() -> NotFoundException.hotel(id));
  }

  // без экранирования "%" в name совпадал бы с любым отелем, "_" — с любым символом
  static String escapeLike(String value) {
    if (value == null) {
      return null;
    }
    return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
  }

  private static String blankToNull(String value) {
    return StringUtils.hasText(value) ? value.trim() : null;
  }
}
