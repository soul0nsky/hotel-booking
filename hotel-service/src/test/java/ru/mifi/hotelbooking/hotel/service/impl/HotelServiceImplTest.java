package ru.mifi.hotelbooking.hotel.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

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
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import ru.mifi.hotelbooking.hotel.dto.HotelPatchRequest;
import ru.mifi.hotelbooking.hotel.dto.HotelRequest;
import ru.mifi.hotelbooking.hotel.entity.Hotel;
import ru.mifi.hotelbooking.hotel.entity.ReservationStatus;
import ru.mifi.hotelbooking.hotel.exception.BadRequestException;
import ru.mifi.hotelbooking.hotel.exception.ConflictException;
import ru.mifi.hotelbooking.hotel.exception.DomainException;
import ru.mifi.hotelbooking.hotel.exception.ErrorCode;
import ru.mifi.hotelbooking.hotel.exception.NotFoundException;
import ru.mifi.hotelbooking.hotel.mapper.HotelMapper;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomReservationRepository;

@ExtendWith(MockitoExtension.class)
class HotelServiceImplTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 11, 1);

  @Mock private HotelRepository hotelRepository;
  @Mock private RoomRepository roomRepository;
  @Mock private RoomReservationRepository reservationRepository;

  private HotelServiceImpl hotelService;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(Instant.parse("2026-11-01T09:00:00Z"), ZoneOffset.UTC);
    hotelService =
        new HotelServiceImpl(
            hotelRepository,
            roomRepository,
            reservationRepository,
            Mappers.getMapper(HotelMapper.class),
            clock);
  }

  @Test
  @DisplayName("Создание отеля сохраняет поля запроса и возвращает id")
  void create_validRequest_savesHotel() {
    // given
    given(hotelRepository.save(any(Hotel.class)))
        .willAnswer(
            invocation -> {
              Hotel hotel = invocation.getArgument(0);
              hotel.setId(7L);
              return hotel;
            });

    // when
    var response = hotelService.create(new HotelRequest("Отель", "Адрес", "Казань"));

    // then
    assertThat(response.id()).isEqualTo(7L);
    assertThat(response.name()).isEqualTo("Отель");
    assertThat(response.city()).isEqualTo("Казань");
  }

  @Test
  @DisplayName("Пустые фильтры списка трактуются как «не задан»")
  void findAll_blankFilters_searchesWithNulls() {
    // given
    var pageable = PageRequest.of(0, 20, Sort.by("name"));
    given(hotelRepository.search(null, "звезда", pageable)).willReturn(new PageImpl<>(List.of()));

    // when
    var page = hotelService.findAll("  ", " звезда ", pageable);

    // then
    assertThat(page.content()).isEmpty();
    verify(hotelRepository).search(null, "звезда", pageable);
  }

  @Test
  @DisplayName("Сортировка по неразрешённому полю — BadRequest, запроса в БД нет")
  void findAll_unsupportedSort_throwsBadRequest() {
    // given
    var pageable = PageRequest.of(0, 20, Sort.by("address"));

    // when / then
    assertThatThrownBy(() -> hotelService.findAll(null, null, pageable))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("address");
    verifyNoInteractions(hotelRepository);
  }

  @Test
  @DisplayName("Нет отеля — HOTEL_NOT_FOUND")
  void findById_missing_throwsNotFound() {
    // given
    given(hotelRepository.findById(5L)).willReturn(Optional.empty());

    // when / then
    assertThatThrownBy(() -> hotelService.findById(5L))
        .isInstanceOf(NotFoundException.class)
        .extracting(ex -> ((DomainException) ex).getCode())
        .isEqualTo(ErrorCode.HOTEL_NOT_FOUND);
  }

  @Test
  @DisplayName("PATCH меняет только переданные поля")
  void update_partialRequest_changesOnlyGivenFields() {
    // given
    Hotel hotel = hotel(1L, "Старое", "Адрес", "Москва");
    given(hotelRepository.findById(1L)).willReturn(Optional.of(hotel));

    // when
    var response = hotelService.update(1L, new HotelPatchRequest("Новое", null, null));

    // then
    assertThat(response.name()).isEqualTo("Новое");
    assertThat(response.address()).isEqualTo("Адрес");
    assertThat(response.city()).isEqualTo("Москва");
  }

  @Test
  @DisplayName(
      "Удаление: блокировка отеля, затем номеров, проверка на «сегодня» из Clock, удаление")
  void delete_noActiveReservations_locksHotelThenRoomsThenDeletes() {
    // given
    given(hotelRepository.findLockedById(1L)).willReturn(Optional.of(hotel(1L, "О", "А", "Г")));
    given(roomRepository.findAllLockedByHotelId(1L)).willReturn(List.of());
    given(
            reservationRepository.existsByRoomHotelIdAndStatusAndEndDateAfter(
                1L, ReservationStatus.ACTIVE, TODAY))
        .willReturn(false);

    // when
    hotelService.delete(1L);

    // then
    InOrder order = inOrder(roomRepository, reservationRepository, hotelRepository);
    order.verify(hotelRepository).findLockedById(1L);
    order.verify(roomRepository).findAllLockedByHotelId(1L);
    order
        .verify(reservationRepository)
        .existsByRoomHotelIdAndStatusAndEndDateAfter(1L, ReservationStatus.ACTIVE, TODAY);
    order.verify(hotelRepository).deleteHotelById(1L);
  }

  @Test
  @DisplayName("Удаление отеля с будущей ACTIVE-резервацией — HOTEL_HAS_ACTIVE_RESERVATIONS")
  void delete_activeReservation_throwsConflict() {
    // given
    given(hotelRepository.findLockedById(1L)).willReturn(Optional.of(hotel(1L, "О", "А", "Г")));
    given(
            reservationRepository.existsByRoomHotelIdAndStatusAndEndDateAfter(
                1L, ReservationStatus.ACTIVE, TODAY))
        .willReturn(true);

    // when / then
    assertThatThrownBy(() -> hotelService.delete(1L))
        .isInstanceOf(ConflictException.class)
        .extracting(ex -> ((DomainException) ex).getCode())
        .isEqualTo(ErrorCode.HOTEL_HAS_ACTIVE_RESERVATIONS);
    verify(hotelRepository, never()).deleteHotelById(any());
  }

  @Test
  @DisplayName("Удаление несуществующего отеля — HOTEL_NOT_FOUND, блокировок нет")
  void delete_missing_throwsNotFound() {
    // given
    given(hotelRepository.findLockedById(9L)).willReturn(Optional.empty());

    // when / then
    assertThatThrownBy(() -> hotelService.delete(9L)).isInstanceOf(NotFoundException.class);
    verifyNoInteractions(roomRepository, reservationRepository);
  }

  @Test
  @DisplayName("Фильтр name: % и _ экранируются и ищутся буквально")
  void findAll_nameWithWildcards_escapesLikePattern() {
    // given
    var pageable = PageRequest.of(0, 20, Sort.by("id"));
    given(hotelRepository.search(null, "50!%!_off!!", pageable))
        .willReturn(new PageImpl<>(List.of()));

    // when
    hotelService.findAll(null, "50%_off!", pageable);

    // then
    verify(hotelRepository).search(null, "50!%!_off!!", pageable);
  }

  private static Hotel hotel(Long id, String name, String address, String city) {
    Hotel hotel = new Hotel();
    hotel.setId(id);
    hotel.setName(name);
    hotel.setAddress(address);
    hotel.setCity(city);
    return hotel;
  }
}
