package ru.mifi.hotelbooking.booking.service.impl;

import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.mifi.hotelbooking.booking.dto.BookingResponse;
import ru.mifi.hotelbooking.booking.dto.PageResponse;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.exception.NotFoundException;
import ru.mifi.hotelbooking.booking.mapper.BookingMapper;
import ru.mifi.hotelbooking.booking.repository.BookingRepository;
import ru.mifi.hotelbooking.booking.security.AuthenticatedUser;
import ru.mifi.hotelbooking.booking.service.BookingQueryService;

@Service
@RequiredArgsConstructor
public class BookingQueryServiceImpl implements BookingQueryService {

  static final Set<String> SORTABLE_FIELDS = Set.of("createdAt", "startDate", "id");

  private final BookingRepository bookingRepository;
  private final BookingMapper bookingMapper;

  @Override
  @Transactional(readOnly = true)
  public PageResponse<BookingResponse> findOwn(
      Long userId, BookingStatus status, Pageable pageable) {
    SortWhitelist.check(pageable, SORTABLE_FIELDS);
    Page<Booking> page =
        status == null
            ? bookingRepository.findByUserId(userId, pageable)
            : bookingRepository.findByUserIdAndStatus(userId, status, pageable);
    return PageResponse.from(page.map(bookingMapper::toResponse));
  }

  @Override
  @Transactional(readOnly = true)
  public BookingResponse findById(Long id, AuthenticatedUser currentUser) {
    Optional<Booking> booking =
        currentUser.admin()
            ? bookingRepository.findById(id)
            : bookingRepository.findByIdAndUserId(id, currentUser.id());
    return booking.map(bookingMapper::toResponse).orElseThrow(() -> NotFoundException.booking(id));
  }
}
