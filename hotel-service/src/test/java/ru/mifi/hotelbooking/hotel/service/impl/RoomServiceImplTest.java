package ru.mifi.hotelbooking.hotel.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import ru.mifi.hotelbooking.hotel.dto.RoomPatchRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomRequest;
import ru.mifi.hotelbooking.hotel.dto.RoomSearchCriteria;
import ru.mifi.hotelbooking.hotel.entity.Hotel;
import ru.mifi.hotelbooking.hotel.entity.ReservationStatus;
import ru.mifi.hotelbooking.hotel.entity.Room;
import ru.mifi.hotelbooking.hotel.exception.BadRequestException;
import ru.mifi.hotelbooking.hotel.exception.DomainException;
import ru.mifi.hotelbooking.hotel.exception.ErrorCode;
import ru.mifi.hotelbooking.hotel.exception.NotFoundException;
import ru.mifi.hotelbooking.hotel.mapper.RoomMapper;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;

@ExtendWith(MockitoExtension.class)
class RoomServiceImplTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 11, 1);
  private static final LocalDate START = LocalDate.of(2026, 11, 10);
  private static final LocalDate END = LocalDate.of(2026, 11, 12);
  private static final PageRequest PAGE = PageRequest.of(0, 20, Sort.by("id"));

  @Mock private RoomRepository roomRepository;
  @Mock private HotelRepository hotelRepository;
  @Mock private RoomReservationRepository reservationRepository;

  private RoomServiceImpl roomService;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(Instant.parse("2026-11-01T09:00:00Z"), ZoneOffset.UTC);
    roomService =
        new RoomServiceImpl(
            roomRepository,
            hotelRepository,
            reservationRepository,
            Mappers.getMapper(RoomMapper.class),
            clock);
  }

  @Test
  @DisplayName("Номер без available создаётся доступным, timesBooked = 0")
  void create_availableNull_createsAvailableRoom() {
    // given
    given(hotelRepository.findById(1L)).willReturn(Optional.of(hotel(1L)));

    // when
    var response = roomService.create(roomRequest("101", null));

    // then
    assertThat(response.available()).isTrue();
    assertThat(response.timesBooked()).isZero();
    assertThat(response.hotelId()).isEqualTo(1L);
    verify(roomRepository).saveAndFlush(any(Room.class));
  }

  @Test
  @DisplayName("Номер в несуществующем отеле — HOTEL_NOT_FOUND")
  void create_missingHotel_throwsNotFound() {
    // given
    given(hotelRepository.findById(1L)).willReturn(Optional.empty());

    // when / then
    assertThatThrownBy(() -> roomService.create(roomRequest("101", true)))
        .extracting(ex -> ((DomainException) ex).getCode())
        .isEqualTo(ErrorCode.HOTEL_NOT_FOUND);
  }

  @Test
  @DisplayName("Номер уже есть в отеле — ROOM_NUMBER_TAKEN без попытки вставки")
  void create_numberTaken_throwsConflict() {
    // given
    given(hotelRepository.findById(1L)).willReturn(Optional.of(hotel(1L)));
    given(roomRepository.existsByHotelIdAndNumber(1L, "101")).willReturn(true);

    // when / then
    assertThatThrownBy(() -> roomService.create(roomRequest("101", true)))
        .extracting(ex -> ((DomainException) ex).getCode())
        .isEqualTo(ErrorCode.ROOM_NUMBER_TAKEN);
    verify(roomRepository, never()).saveAndFlush(any());
  }

  @Test
  @DisplayName("Гонка: UNIQUE (hotel_id, number) при flush превращается в ROOM_NUMBER_TAKEN")
  void create_uniqueViolationOnFlush_throwsConflict() {
    // given
    given(hotelRepository.findById(1L)).willReturn(Optional.of(hotel(1L)));
    given(roomRepository.saveAndFlush(any()))
        .willThrow(
            new DataIntegrityViolationException(
                "dup",
                new SQLException("Unique index violation: PUBLIC.UQ_ROOMS_HOTEL_NUMBER_INDEX_4")));

    // when / then
    assertThatThrownBy(() -> roomService.create(roomRequest("101", true)))
        .extracting(ex -> ((DomainException) ex).getCode())
        .isEqualTo(ErrorCode.ROOM_NUMBER_TAKEN);
  }

  @Test
  @DisplayName("Другое нарушение целостности не маскируется под ROOM_NUMBER_TAKEN")
  void create_otherIntegrityViolation_rethrows() {
    // given
    given(hotelRepository.findById(1L)).willReturn(Optional.of(hotel(1L)));
    given(roomRepository.saveAndFlush(any()))
        .willThrow(
            new DataIntegrityViolationException("x", new SQLException("CK_ROOMS_PRICE violated")));

    // when / then
    assertThatThrownBy(() -> roomService.create(roomRequest("101", true)))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("Только startDate без endDate — BadRequest")
  void findAll_onlyStartDate_throwsBadRequest() {
    // given
    var criteria = new RoomSearchCriteria(null, null, true, START, null);

    // when / then
    assertThatThrownBy(() -> roomService.findAll(criteria, PAGE))
        .isInstanceOf(BadRequestException.class)
        .hasMessage("startDate and endDate must be given together");
    verifyNoInteractions(roomRepository);
  }

  @Test
  @DisplayName("endDate = startDate — BadRequest (интервал пуст)")
  void findAll_endEqualsStart_throwsBadRequest() {
    // given
    var criteria = new RoomSearchCriteria(null, null, true, START, START);

    // when / then
    assertThatThrownBy(() -> roomService.findAll(criteria, PAGE))
        .isInstanceOf(BadRequestException.class)
        .hasMessage("endDate must be after startDate");
  }

  @Test
  @DisplayName("Сортировка по неразрешённому полю — BadRequest")
  void findAll_unsupportedSort_throwsBadRequest() {
    // given
    var criteria = new RoomSearchCriteria(null, null, true, null, null);

    // when / then
    assertThatThrownBy(() -> roomService.findAll(criteria, PageRequest.of(0, 20, Sort.by("hotel"))))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  @DisplayName("С датами ищутся свободные номера (без пересечений)")
  void findAll_withDates_searchesFreeRooms() {
    // given
    var criteria = new RoomSearchCriteria(1L, 2, true, START, END);
    given(roomRepository.searchFree(1L, 2, START, END, PAGE))
        .willReturn(new PageImpl<>(List.of(room(3L, 0))));

    // when
    var page = roomService.findAll(criteria, PAGE);

    // then
    assertThat(page.content()).extracting("id").containsExactly(3L);
  }

  @Test
  @DisplayName("available=false: даты игнорируются, ищутся выведенные из эксплуатации")
  void findAll_unavailable_ignoresDates() {
    // given
    var criteria = new RoomSearchCriteria(null, null, false, START, END);
    given(roomRepository.search(false, null, null, PAGE)).willReturn(new PageImpl<>(List.of()));

    // when
    roomService.findAll(criteria, PAGE);

    // then
    verify(roomRepository).search(false, null, null, PAGE);
    verify(roomRepository, never()).searchFree(any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("available=false с неполной парой дат — не ошибка: даты не проверяются")
  void findAll_unavailableWithOnlyStartDate_doesNotValidateDates() {
    // given
    var criteria = new RoomSearchCriteria(null, null, false, START, null);
    given(roomRepository.search(false, null, null, PAGE)).willReturn(new PageImpl<>(List.of()));

    // when
    var page = roomService.findAll(criteria, PAGE);

    // then
    assertThat(page.content()).isEmpty();
    verify(roomRepository).search(false, null, null, PAGE);
  }

  @Test
  @DisplayName("Рекомендации: limit превращается в первую страницу такого размера")
  void recommend_validDates_passesLimit() {
    // given
    var criteria = new RoomSearchCriteria(1L, null, true, START, END);
    given(roomRepository.recommend(1L, null, START, END, PageRequest.of(0, 3)))
        .willReturn(List.of(room(3L, 0), room(2L, 1)));

    // when
    var rooms = roomService.recommend(criteria, 3);

    // then
    assertThat(rooms).extracting("id").containsExactly(3L, 2L);
  }

  @Test
  @DisplayName("Рекомендации с endDate раньше startDate — BadRequest")
  void recommend_endBeforeStart_throwsBadRequest() {
    // given
    var criteria = new RoomSearchCriteria(null, null, true, END, START);

    // when / then
    assertThatThrownBy(() -> roomService.recommend(criteria, 10))
        .isInstanceOf(BadRequestException.class);
    verifyNoInteractions(roomRepository);
  }

  @Test
  @DisplayName("PATCH на номер, занятый другим номером отеля — ROOM_NUMBER_TAKEN")
  void update_numberTakenByOtherRoom_throwsConflict() {
    // given
    given(roomRepository.findLockedById(1L)).willReturn(Optional.of(room(1L, 0)));
    given(roomRepository.existsByHotelIdAndNumberAndIdNot(1L, "102", 1L)).willReturn(true);

    // when / then
    assertThatThrownBy(() -> roomService.update(1L, new RoomPatchRequest("102", null, null, null)))
        .extracting(ex -> ((DomainException) ex).getCode())
        .isEqualTo(ErrorCode.ROOM_NUMBER_TAKEN);
  }

  @Test
  @DisplayName("PATCH меняет только переданные поля, timesBooked не трогает")
  void update_partialRequest_changesOnlyGivenFields() {
    // given
    given(roomRepository.findLockedById(1L)).willReturn(Optional.of(room(1L, 2)));

    // when
    var response =
        roomService.update(1L, new RoomPatchRequest(null, 4, new BigDecimal("9000.00"), false));

    // then
    assertThat(response.number()).isEqualTo("101");
    assertThat(response.capacity()).isEqualTo(4);
    assertThat(response.pricePerNight()).isEqualByComparingTo("9000.00");
    assertThat(response.available()).isFalse();
    assertThat(response.timesBooked()).isEqualTo(2);
  }

  @Test
  @DisplayName("PATCH несуществующего номера — ROOM_NOT_FOUND")
  void update_missing_throwsNotFound() {
    // given
    given(roomRepository.findLockedById(99L)).willReturn(Optional.empty());

    // when / then
    assertThatThrownBy(() -> roomService.update(99L, new RoomPatchRequest(null, 3, null, null)))
        .isInstanceOf(NotFoundException.class)
        .extracting(ex -> ((DomainException) ex).getCode())
        .isEqualTo(ErrorCode.ROOM_NOT_FOUND);
  }

  @Test
  @DisplayName(
      "Удаление номера с ACTIVE-резервацией после «сегодня» — ROOM_HAS_ACTIVE_RESERVATIONS")
  void delete_activeReservation_throwsConflict() {
    // given
    given(roomRepository.findLockedById(1L)).willReturn(Optional.of(room(1L, 1)));
    given(
            reservationRepository.existsByRoomIdAndStatusAndEndDateAfter(
                1L, ReservationStatus.ACTIVE, TODAY))
        .willReturn(true);

    // when / then
    assertThatThrownBy(() -> roomService.delete(1L))
        .extracting(ex -> ((DomainException) ex).getCode())
        .isEqualTo(ErrorCode.ROOM_HAS_ACTIVE_RESERVATIONS);
    verify(roomRepository, never()).deleteRoomById(any());
  }

  @Test
  @DisplayName("Удаление свободного номера идёт под блокировкой строки")
  void delete_noActiveReservations_deletesLockedRoom() {
    // given
    given(roomRepository.findLockedById(12L)).willReturn(Optional.of(room(12L, 0)));

    // when
    roomService.delete(12L);

    // then
    verify(roomRepository).findLockedById(12L);
    verify(roomRepository).deleteRoomById(12L);
  }

  @Test
  @DisplayName("Удаление несуществующего номера — ROOM_NOT_FOUND")
  void delete_missing_throwsNotFound() {
    // given
    given(roomRepository.findLockedById(99L)).willReturn(Optional.empty());

    // when / then
    assertThatThrownBy(() -> roomService.delete(99L))
        .isInstanceOf(NotFoundException.class)
        .extracting(ex -> ((DomainException) ex).getCode())
        .isEqualTo(ErrorCode.ROOM_NOT_FOUND);
  }

  private static RoomRequest roomRequest(String number, Boolean available) {
    return new RoomRequest(1L, number, 2, new BigDecimal("4500.00"), available);
  }

  private static Hotel hotel(Long id) {
    Hotel hotel = new Hotel();
    hotel.setId(id);
    return hotel;
  }

  private static Room room(Long id, int timesBooked) {
    Room room = new Room();
    room.setId(id);
    room.setHotel(hotel(1L));
    room.setNumber("101");
    room.setCapacity(2);
    room.setPricePerNight(new BigDecimal("4500.00"));
    room.setTimesBooked(timesBooked);
    return room;
  }
}
