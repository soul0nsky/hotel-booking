package ru.mifi.hotelbooking.hotel.service.impl;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.mifi.hotelbooking.hotel.dto.PageResponse;
import ru.mifi.hotelbooking.hotel.dto.RoomPatchRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomResponse;
import ru.mifi.hotelbooking.hotel.dto.RoomSearchCriteria;
import ru.mifi.hotelbooking.hotel.entity.Hotel;
import ru.mifi.hotelbooking.hotel.entity.ReservationStatus;
import ru.mifi.hotelbooking.hotel.entity.Room;
import ru.mifi.hotelbooking.hotel.exception.BadRequestException;
import ru.mifi.hotelbooking.hotel.exception.ConflictException;
import ru.mifi.hotelbooking.hotel.exception.NotFoundException;
import ru.mifi.hotelbooking.hotel.mapper.RoomMapper;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;
import ru.mifi.hotelbooking.hotel.service.RoomService;

@Slf4j
@Service
@RequiredArgsConstructor
public class RoomServiceImpl implements RoomService {

  static final Set<String> SORTABLE_FIELDS =
      Set.of("id", "number", "pricePerNight", "capacity", "timesBooked");

  private static final String NUMBER_CONSTRAINT = "UQ_ROOMS_HOTEL_NUMBER";

  private final RoomRepository roomRepository;
  private final HotelRepository hotelRepository;
  private final RoomReservationRepository reservationRepository;
  private final RoomMapper roomMapper;
  private final Clock clock;

  @Override
  @Transactional
  public RoomResponse create(RoomRequest request) {
    Hotel hotel =
        hotelRepository
            .findById(request.hotelId())
            .orElseThrow(() -> NotFoundException.hotel(request.hotelId()));
    if (roomRepository.existsByHotelIdAndNumber(hotel.getId(), request.number())) {
      throw ConflictException.roomNumberTaken(hotel.getId(), request.number());
    }
    Room room = roomMapper.toEntity(request);
    room.setHotel(hotel);
    saveAndFlush(room);
    log.info("room {} created in hotel {}", room.getId(), hotel.getId());
    return roomMapper.toResponse(room);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<RoomResponse> findAll(RoomSearchCriteria criteria, Pageable pageable) {
    RequestGuards.requireAllowedSort(pageable, SORTABLE_FIELDS);
    // для available=false даты игнорируются (контракт) — и неполная пара не ошибка
    if (criteria.available()) {
      RequestGuards.requireDatePair(criteria.startDate(), criteria.endDate());
    }
    return PageResponse.from(search(criteria, pageable).map(roomMapper::toResponse));
  }

  @Override
  @Transactional(readOnly = true)
  public List<RoomResponse> recommend(RoomSearchCriteria criteria, int limit) {
    if (criteria.startDate() == null || criteria.endDate() == null) {
      throw new BadRequestException("startDate and endDate are required");
    }
    RequestGuards.requireDatePair(criteria.startDate(), criteria.endDate());
    return roomRepository
        .recommend(
            criteria.hotelId(),
            criteria.minCapacity(),
            criteria.startDate(),
            criteria.endDate(),
            PageRequest.of(0, limit))
        .stream()
        .map(roomMapper::toResponse)
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public RoomResponse findById(Long id) {
    return roomMapper.toResponse(getRoom(id));
  }

  @Override
  @Transactional
  public RoomResponse update(Long id, RoomPatchRequest request) {
    // та же блокировка, что у confirm и release: строка пишется целиком, и прочитанный без неё
    // times_booked затёр бы параллельный +1
    Room room = roomRepository.findLockedById(id).orElseThrow(() -> NotFoundException.room(id));
    Long hotelId = room.getHotel().getId();
    if (request.number() != null
        && roomRepository.existsByHotelIdAndNumberAndIdNot(hotelId, request.number(), id)) {
      throw ConflictException.roomNumberTaken(hotelId, request.number());
    }
    roomMapper.update(request, room);
    saveAndFlush(room);
    log.info("room {} updated", id);
    return roomMapper.toResponse(room);
  }

  @Override
  @Transactional
  public void delete(Long id) {
    // блокировка строки номера: параллельный confirm не вставит резервацию между проверкой и
    // удалением
    roomRepository.findLockedById(id).orElseThrow(() -> NotFoundException.room(id));
    if (reservationRepository.existsByRoomIdAndStatusAndEndDateAfter(
        id, ReservationStatus.ACTIVE, LocalDate.now(clock))) {
      log.info("room {} delete rejected: active reservations", id);
      throw ConflictException.roomHasActiveReservations(id);
    }
    roomRepository.deleteRoomById(id);
    log.info("room {} deleted", id);
  }

  private Page<Room> search(RoomSearchCriteria criteria, Pageable pageable) {
    // available=false — выведенные из эксплуатации номера: занятость на даты для них не важна
    if (!criteria.available() || criteria.startDate() == null) {
      return roomRepository.search(
          criteria.available(), criteria.hotelId(), criteria.minCapacity(), pageable);
    }
    return roomRepository.searchFree(
        criteria.hotelId(),
        criteria.minCapacity(),
        criteria.startDate(),
        criteria.endDate(),
        pageable);
  }

  // предварительная проверка номера не закрывает гонку двух запросов — её закрывает UNIQUE схемы
  private void saveAndFlush(Room room) {
    try {
      roomRepository.saveAndFlush(room);
    } catch (DataIntegrityViolationException ex) {
      if (ConstraintViolations.isViolated(ex, NUMBER_CONSTRAINT)) {
        throw ConflictException.roomNumberTaken(room.getHotel().getId(), room.getNumber());
      }
      throw ex;
    }
  }

  private Room getRoom(Long id) {
    return roomRepository.findById(id).orElseThrow(() -> NotFoundException.room(id));
  }
}
