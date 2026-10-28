package ru.mifi.hotelbooking.booking.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.support.FixedClockConfig;

@DataJpaTest
@Import(FixedClockConfig.class)
@ActiveProfiles("test")
class BookingRepositoryTest {

  private static final PageRequest PAGE = PageRequest.of(0, 20, Sort.by("id"));

  @Autowired private BookingRepository bookingRepository;
  @Autowired private UserRepository userRepository;

  private User alice;
  private User bob;

  @BeforeEach
  void setUp() {
    alice = userRepository.save(user("alice"));
    bob = userRepository.save(user("bob"));
  }

  @Test
  @DisplayName("Повтор requestId у того же пользователя нарушает UNIQUE(user_id, request_id)")
  void save_sameUserAndRequestId_violatesUnique() {
    // given
    UUID requestId = UUID.randomUUID();
    bookingRepository.saveAndFlush(booking(alice, requestId, BookingStatus.CONFIRMED));

    // when / then
    assertThatThrownBy(
            () -> bookingRepository.saveAndFlush(booking(alice, requestId, BookingStatus.PENDING)))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("Тот же requestId у разных пользователей допустим: ключ — пара")
  void save_sameRequestIdDifferentUsers_allowed() {
    // given
    UUID requestId = UUID.randomUUID();
    bookingRepository.saveAndFlush(booking(alice, requestId, BookingStatus.CONFIRMED));

    // when
    Booking second =
        bookingRepository.saveAndFlush(booking(bob, requestId, BookingStatus.CONFIRMED));

    // then
    assertThat(second.getId()).isNotNull();
  }

  @Test
  @DisplayName("createdAt и updatedAt выставляются от бина Clock")
  void save_newBooking_timestampsFromClock() {
    // given
    Booking booking = booking(alice, UUID.randomUUID(), BookingStatus.PENDING);

    // when
    Booking saved = bookingRepository.saveAndFlush(booking);

    // then
    assertThat(saved.getCreatedAt()).isEqualTo(FixedClockConfig.NOW);
    assertThat(saved.getUpdatedAt()).isEqualTo(FixedClockConfig.NOW);
    assertThat(alice.getCreatedAt()).isEqualTo(FixedClockConfig.NOW);
  }

  @Test
  @DisplayName("findByUserId отдаёт только брони этого пользователя")
  void findByUserId_returnsOnlyOwn() {
    // given
    Booking own =
        bookingRepository.save(booking(alice, UUID.randomUUID(), BookingStatus.CONFIRMED));
    bookingRepository.save(booking(bob, UUID.randomUUID(), BookingStatus.CONFIRMED));

    // when
    var page = bookingRepository.findByUserId(alice.getId(), PAGE);

    // then
    assertThat(page.getContent()).extracting(Booking::getId).containsExactly(own.getId());
  }

  @Test
  @DisplayName("findByUserIdAndStatus фильтрует по статусу в пределах своих броней")
  void findByUserIdAndStatus_filtersByStatus() {
    // given
    bookingRepository.save(booking(alice, UUID.randomUUID(), BookingStatus.CONFIRMED));
    Booking cancelled =
        bookingRepository.save(booking(alice, UUID.randomUUID(), BookingStatus.CANCELLED));
    bookingRepository.save(booking(bob, UUID.randomUUID(), BookingStatus.CANCELLED));

    // when
    var page =
        bookingRepository.findByUserIdAndStatus(alice.getId(), BookingStatus.CANCELLED, PAGE);

    // then
    assertThat(page.getContent()).extracting(Booking::getId).containsExactly(cancelled.getId());
  }

  @Test
  @DisplayName("findByIdAndUserId не находит чужую бронь")
  void findByIdAndUserId_foreign_isEmpty() {
    // given
    Booking bobs = bookingRepository.save(booking(bob, UUID.randomUUID(), BookingStatus.CONFIRMED));

    // when
    var found = bookingRepository.findByIdAndUserId(bobs.getId(), alice.getId());

    // then
    assertThat(found).isEmpty();
    assertThat(bookingRepository.findByIdAndUserId(bobs.getId(), bob.getId())).isPresent();
  }

  @Test
  @DisplayName("existsByUserId — true только при наличии броней")
  void existsByUserId_reflectsBookings() {
    // given
    bookingRepository.save(booking(alice, UUID.randomUUID(), BookingStatus.CANCELLED));

    // when
    boolean aliceHas = bookingRepository.existsByUserId(alice.getId());
    boolean bobHas = bookingRepository.existsByUserId(bob.getId());

    // then
    assertThat(aliceHas).isTrue();
    assertThat(bobHas).isFalse();
  }

  @Test
  @DisplayName("Условный переход PENDING → CONFIRMED срабатывает, пока бронь PENDING")
  void transitionStatus_fromPending_updatesRow() {
    // given
    Booking pending =
        bookingRepository.saveAndFlush(booking(alice, UUID.randomUUID(), BookingStatus.PENDING));
    var later = FixedClockConfig.NOW.plusSeconds(5);

    // when
    int updated =
        bookingRepository.transitionStatus(
            pending.getId(), BookingStatus.PENDING, BookingStatus.CONFIRMED, later);

    // then
    assertThat(updated).isEqualTo(1);
    Booking reloaded = bookingRepository.findById(pending.getId()).orElseThrow();
    assertThat(reloaded.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    assertThat(reloaded.getUpdatedAt()).isEqualTo(later);
  }

  @Test
  @DisplayName("Условный переход проигран, если бронь уже не PENDING (её отменил reaper)")
  void transitionStatus_notPendingAnymore_updatesNothing() {
    // given
    Booking cancelled =
        bookingRepository.saveAndFlush(booking(alice, UUID.randomUUID(), BookingStatus.CANCELLED));

    // when
    int updated =
        bookingRepository.transitionStatus(
            cancelled.getId(),
            BookingStatus.PENDING,
            BookingStatus.CONFIRMED,
            FixedClockConfig.NOW);

    // then
    assertThat(updated).isZero();
    assertThat(bookingRepository.findById(cancelled.getId()).orElseThrow().getStatus())
        .isEqualTo(BookingStatus.CANCELLED);
  }

  @Test
  @DisplayName("Дубликат логина нарушает UNIQUE(username)")
  void saveUser_duplicateUsername_violatesUnique() {
    // given
    User duplicate = user("alice");

    // when / then
    assertThatThrownBy(() -> userRepository.saveAndFlush(duplicate))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  private static User user(String username) {
    User user = new User();
    user.setUsername(username);
    user.setPassword("$2a$10$hash");
    user.setRole(Role.USER);
    return user;
  }

  private static Booking booking(User user, UUID requestId, BookingStatus status) {
    Booking booking = new Booking();
    booking.setUserId(user.getId());
    booking.setRoomId(1L);
    booking.setStartDate(LocalDate.parse("2026-11-07"));
    booking.setEndDate(LocalDate.parse("2026-11-10"));
    booking.setStatus(status);
    booking.setRequestId(requestId);
    return booking;
  }
}
