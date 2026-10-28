package ru.mifi.hotelbooking.hotel.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.mifi.hotelbooking.hotel.entity.Hotel;
import ru.mifi.hotelbooking.hotel.exception.BadRequestException;
import ru.mifi.hotelbooking.hotel.exception.DomainException;
import ru.mifi.hotelbooking.hotel.exception.ErrorCode;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;

@ExtendWith(MockitoExtension.class)
class StatsServiceImplTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 11, 1);

  @Mock private HotelRepository hotelRepository;
  @Mock private RoomRepository roomRepository;

  private StatsServiceImpl statsService;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(Instant.parse("2026-11-01T09:00:00Z"), ZoneOffset.UTC);
    statsService = new StatsServiceImpl(hotelRepository, roomRepository, clock);
  }

  @Test
  @DisplayName("Без from/to: to = сегодня из Clock, from = to − 30 дней")
  void hotelStats_noPeriod_usesDefaults() {
    // given
    given(hotelRepository.findById(1L)).willReturn(Optional.of(hotel()));
    given(roomRepository.occupancyByHotel(1L, TODAY.minusDays(30), TODAY)).willReturn(List.of());

    // when
    var stats = statsService.hotelStats(1L, null, null);

    // then
    assertThat(stats.from()).isEqualTo(LocalDate.of(2026, 10, 2));
    assertThat(stats.to()).isEqualTo(TODAY);
    assertThat(stats.nightsInPeriod()).isEqualTo(30);
    assertThat(stats.occupancyRate()).isEqualByComparingTo("0").hasToString("0.0000");
  }

  @Test
  @DisplayName("Только to: from = to − 30 дней")
  void overallStats_onlyTo_fromIsThirtyDaysBefore() {
    // given
    LocalDate to = LocalDate.of(2026, 12, 31);
    given(hotelRepository.occupancyByHotels(to.minusDays(30), to)).willReturn(List.of());

    // when
    var stats = statsService.overallStats(null, to);

    // then
    assertThat(stats.from()).isEqualTo(LocalDate.of(2026, 12, 1));
    assertThat(stats.totalOccupancyRate()).hasToString("0.0000");
  }

  @ParameterizedTest(name = "from={0}, to={1} -> 400")
  @CsvSource({
    "2026-11-01, 2026-11-01", // пустой период
    "2026-11-02, 2026-11-01", // to раньше from
    "2025-01-01, 2026-01-03" // 367 дней
  })
  @DisplayName("Неверный период — BadRequest, в БД не ходим")
  void hotelStats_invalidPeriod_throwsBadRequest(LocalDate from, LocalDate to) {
    // when / then
    assertThatThrownBy(() -> statsService.hotelStats(1L, from, to))
        .isInstanceOf(BadRequestException.class);
    verifyNoInteractions(hotelRepository, roomRepository);
  }

  @Test
  @DisplayName("Период ровно 366 дней допустим")
  void overallStats_366Days_isAllowed() {
    // given
    LocalDate from = LocalDate.of(2025, 1, 1);
    LocalDate to = from.plusDays(366);
    given(hotelRepository.occupancyByHotels(from, to)).willReturn(List.of());

    // when
    var stats = statsService.overallStats(from, to);

    // then
    assertThat(stats.to()).isEqualTo(to);
    verify(roomRepository).mostBooked(any());
  }

  @Test
  @DisplayName("Нет отеля — HOTEL_NOT_FOUND")
  void hotelStats_missingHotel_throwsNotFound() {
    // given
    given(hotelRepository.findById(9L)).willReturn(Optional.empty());

    // when / then
    assertThatThrownBy(() -> statsService.hotelStats(9L, null, null))
        .extracting(ex -> ((DomainException) ex).getCode())
        .isEqualTo(ErrorCode.HOTEL_NOT_FOUND);
  }

  private static Hotel hotel() {
    Hotel hotel = new Hotel();
    hotel.setId(1L);
    hotel.setName("Отель");
    return hotel;
  }
}
