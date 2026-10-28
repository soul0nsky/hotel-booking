package ru.mifi.hotelbooking.booking.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import ru.mifi.hotelbooking.booking.dto.BookingResponse;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.exception.BadRequestException;
import ru.mifi.hotelbooking.booking.exception.ErrorCode;
import ru.mifi.hotelbooking.booking.exception.NotFoundException;
import ru.mifi.hotelbooking.booking.mapper.BookingMapper;
import ru.mifi.hotelbooking.booking.repository.BookingRepository;
import ru.mifi.hotelbooking.booking.security.AuthenticatedUser;

@ExtendWith(MockitoExtension.class)
class BookingQueryServiceImplTest {

  private static final PageRequest DEFAULT_PAGE =
      PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt"));

  @Mock private BookingRepository bookingRepository;

  private BookingQueryServiceImpl bookingQueryService;

  @BeforeEach
  void setUp() {
    bookingQueryService =
        new BookingQueryServiceImpl(bookingRepository, Mappers.getMapper(BookingMapper.class));
  }

  @Test
  @DisplayName("Без status ищутся все брони пользователя")
  void findOwn_noStatus_queriesByUserOnly() {
    // given
    given(bookingRepository.findByUserId(2L, DEFAULT_PAGE))
        .willReturn(new PageImpl<>(List.of(booking(5L, 2L)), DEFAULT_PAGE, 1));

    // when
    var page = bookingQueryService.findOwn(2L, null, DEFAULT_PAGE);

    // then
    assertThat(page.content()).extracting(BookingResponse::id).containsExactly(5L);
    assertThat(page.content().get(0).userId()).isEqualTo(2L);
  }

  @Test
  @DisplayName("С status ищутся только брони пользователя в этом статусе")
  void findOwn_withStatus_queriesByUserAndStatus() {
    // given
    given(bookingRepository.findByUserIdAndStatus(2L, BookingStatus.CANCELLED, DEFAULT_PAGE))
        .willReturn(new PageImpl<>(List.of(), DEFAULT_PAGE, 0));

    // when
    var page = bookingQueryService.findOwn(2L, BookingStatus.CANCELLED, DEFAULT_PAGE);

    // then
    assertThat(page.totalElements()).isZero();
    verify(bookingRepository, never()).findByUserId(any(), any());
  }

  @Test
  @DisplayName("Сортировка по startDate разрешена")
  void findOwn_sortByStartDate_allowed() {
    // given
    var pageable = PageRequest.of(0, 20, Sort.by("startDate"));
    given(bookingRepository.findByUserId(2L, pageable))
        .willReturn(new PageImpl<>(List.of(), pageable, 0));

    // when
    var page = bookingQueryService.findOwn(2L, null, pageable);

    // then
    assertThat(page.page()).isZero();
  }

  @Test
  @DisplayName("Сортировка по полю вне белого списка — BAD_REQUEST до запроса в БД")
  void findOwn_sortByUserId_throwsBadRequest() {
    // given
    var pageable = PageRequest.of(0, 20, Sort.by("userId"));

    // when / then
    assertThatThrownBy(() -> bookingQueryService.findOwn(2L, null, pageable))
        .isInstanceOf(BadRequestException.class)
        .extracting("code")
        .isEqualTo(ErrorCode.BAD_REQUEST);
    verify(bookingRepository, never()).findByUserId(any(), any());
  }

  @Test
  @DisplayName("Своя бронь находится по паре id + userId")
  void findById_ownBooking_returnsIt() {
    // given
    given(bookingRepository.findByIdAndUserId(5L, 2L)).willReturn(Optional.of(booking(5L, 2L)));

    // when
    BookingResponse response = bookingQueryService.findById(5L, new AuthenticatedUser(2L, false));

    // then
    assertThat(response.id()).isEqualTo(5L);
  }

  @Test
  @DisplayName("Чужая бронь для USER — BOOKING_NOT_FOUND, поиск без чужих")
  void findById_foreignBooking_throwsNotFound() {
    // given
    given(bookingRepository.findByIdAndUserId(5L, 3L)).willReturn(Optional.empty());

    // when / then
    assertThatThrownBy(() -> bookingQueryService.findById(5L, new AuthenticatedUser(3L, false)))
        .isInstanceOf(NotFoundException.class)
        .extracting("code")
        .isEqualTo(ErrorCode.BOOKING_NOT_FOUND);
    verify(bookingRepository, never()).findById(any());
  }

  @Test
  @DisplayName("ADMIN видит любую бронь")
  void findById_admin_returnsForeignBooking() {
    // given
    given(bookingRepository.findById(5L)).willReturn(Optional.of(booking(5L, 2L)));

    // when
    BookingResponse response = bookingQueryService.findById(5L, new AuthenticatedUser(1L, true));

    // then
    assertThat(response.userId()).isEqualTo(2L);
  }

  @Test
  @DisplayName("Несуществующая бронь для ADMIN — BOOKING_NOT_FOUND")
  void findById_adminMissing_throwsNotFound() {
    // given
    given(bookingRepository.findById(404L)).willReturn(Optional.empty());

    // when / then
    assertThatThrownBy(() -> bookingQueryService.findById(404L, new AuthenticatedUser(1L, true)))
        .isInstanceOf(NotFoundException.class)
        .hasMessage("Booking 404 not found");
  }

  private static Booking booking(Long id, Long userId) {
    Booking booking = new Booking();
    booking.setId(id);
    booking.setUserId(userId);
    booking.setRoomId(1L);
    booking.setStartDate(LocalDate.parse("2026-11-07"));
    booking.setEndDate(LocalDate.parse("2026-11-10"));
    booking.setStatus(BookingStatus.CONFIRMED);
    booking.setRequestId(UUID.randomUUID());
    return booking;
  }
}
