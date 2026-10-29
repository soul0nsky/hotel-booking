package ru.mifi.hotelbooking.booking.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.repository.BookingRepository;
import ru.mifi.hotelbooking.booking.repository.UserRepository;
import ru.mifi.hotelbooking.booking.support.TestJwt;
import ru.mifi.hotelbooking.booking.support.TestSecurityConfig;

/** Полный стек на H2 без сидов: контроллер → сервис → репозиторий → схема Flyway. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestSecurityConfig.class)
@ActiveProfiles("test")
class UserAndBookingApiIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private UserRepository userRepository;
  @Autowired private BookingRepository bookingRepository;
  @Autowired private PasswordEncoder passwordEncoder;

  @AfterEach
  void cleanUp() {
    bookingRepository.deleteAll();
    userRepository.deleteAll();
  }

  @Test
  @DisplayName(
      "Удаление пользователя с бронью — 409 USER_HAS_BOOKINGS, пользователь и бронь на месте")
  void deleteUser_withBookings_returns409AndKeepsUser() throws Exception {
    // given
    User admin = userRepository.save(user("root", Role.ADMIN));
    User owner = userRepository.save(user("owner", Role.USER));
    bookingRepository.save(booking(owner, BookingStatus.CANCELLED));

    // when
    var result =
        mockMvc.perform(
            delete("/api/users/{id}", owner.getId())
                .with(TestJwt.admin(admin.getId()))
                .with(csrf()));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("USER_HAS_BOOKINGS"));
    assertThat(userRepository.existsById(owner.getId())).isTrue();
    assertThat(bookingRepository.existsByUserId(owner.getId())).isTrue();
  }

  @Test
  @DisplayName("Удаление пользователя без броней — 204, строки нет")
  void deleteUser_withoutBookings_returns204() throws Exception {
    // given
    User admin = userRepository.save(user("root", Role.ADMIN));
    User idle = userRepository.save(user("idle", Role.USER));

    // when
    var result =
        mockMvc.perform(
            delete("/api/users/{id}", idle.getId())
                .with(TestJwt.admin(admin.getId()))
                .with(csrf()));

    // then
    result.andExpect(status().isNoContent());
    assertThat(userRepository.existsById(idle.getId())).isFalse();
  }

  @Test
  @DisplayName("Созданный пользователь хранит BCrypt-хэш, повтор логина — 409")
  void createUser_storesBcryptHash_andDuplicateIs409() throws Exception {
    // given
    String body =
        """
        {"username":"carol","password":"secret123","role":"USER"}""";

    // when
    mockMvc
        .perform(
            post("/api/users")
                .with(TestJwt.admin(1))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.createdAt").value(TestSecurityConfig.NOW.toString()));
    var duplicate =
        mockMvc.perform(
            post("/api/users")
                .with(TestJwt.admin(1))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));

    // then
    duplicate
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("USERNAME_TAKEN"));
    User stored = userRepository.findByUsername("carol").orElseThrow();
    assertThat(stored.getPassword()).startsWith("$2a$10$").isNotEqualTo("secret123");
    assertThat(passwordEncoder.matches("secret123", stored.getPassword())).isTrue();
  }

  @Test
  @DisplayName("GET /api/bookings отдаёт только брони владельца токена")
  void getBookings_returnsOnlyOwn() throws Exception {
    // given
    User alice = userRepository.save(user("alice", Role.USER));
    User bob = userRepository.save(user("bob", Role.USER));
    Booking aliceConfirmed = bookingRepository.save(booking(alice, BookingStatus.CONFIRMED));
    Booking aliceCancelled = bookingRepository.save(booking(alice, BookingStatus.CANCELLED));
    bookingRepository.save(booking(bob, BookingStatus.CONFIRMED));

    // when
    var all =
        mockMvc.perform(
            get("/api/bookings").param("sort", "id,asc").with(TestJwt.user(alice.getId())));
    var cancelledOnly =
        mockMvc.perform(
            get("/api/bookings").param("status", "CANCELLED").with(TestJwt.user(alice.getId())));

    // then
    all.andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[0].id").value(aliceConfirmed.getId()))
        .andExpect(jsonPath("$.content[1].id").value(aliceCancelled.getId()))
        .andExpect(jsonPath("$.content[*].userId").value(everyItem(is(alice.getId().intValue()))));
    cancelledOnly
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].status").value("CANCELLED"));
  }

  @Test
  @DisplayName("page и size режут список своих броней, чужие в totalElements не входят")
  void getBookings_secondPage_returnsRemainingOwn() throws Exception {
    // given
    User alice = userRepository.save(user("alice", Role.USER));
    User bob = userRepository.save(user("bob", Role.USER));
    bookingRepository.save(booking(alice, BookingStatus.CONFIRMED));
    bookingRepository.save(booking(alice, BookingStatus.CONFIRMED));
    Booking aliceThird = bookingRepository.save(booking(alice, BookingStatus.CANCELLED));
    bookingRepository.save(booking(bob, BookingStatus.CONFIRMED));

    // when
    var result =
        mockMvc.perform(
            get("/api/bookings")
                .param("page", "1")
                .param("size", "2")
                .param("sort", "id,asc")
                .with(TestJwt.user(alice.getId())));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page").value(1))
        .andExpect(jsonPath("$.size").value(2))
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.totalPages").value(2))
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value(aliceThird.getId()));
  }

  @Test
  @DisplayName("Сортировка по полю вне белого списка — 400 BAD_REQUEST")
  void getBookings_sortByForbiddenField_returns400() throws Exception {
    // given
    User alice = userRepository.save(user("alice", Role.USER));

    // when
    var result =
        mockMvc.perform(
            get("/api/bookings").param("sort", "hotelReleased").with(TestJwt.user(alice.getId())));

    // then
    result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("BAD_REQUEST"));
  }

  @Test
  @DisplayName("Чужая бронь: USER — 404 BOOKING_NOT_FOUND, ADMIN — 200")
  void getBooking_foreign_userGets404_adminGets200() throws Exception {
    // given
    User alice = userRepository.save(user("alice", Role.USER));
    User bob = userRepository.save(user("bob", Role.USER));
    User admin = userRepository.save(user("root", Role.ADMIN));
    Booking alices = bookingRepository.save(booking(alice, BookingStatus.CONFIRMED));

    // when
    var asBob =
        mockMvc.perform(get("/api/bookings/{id}", alices.getId()).with(TestJwt.user(bob.getId())));
    var asOwner =
        mockMvc.perform(
            get("/api/bookings/{id}", alices.getId()).with(TestJwt.user(alice.getId())));
    var asAdmin =
        mockMvc.perform(
            get("/api/bookings/{id}", alices.getId()).with(TestJwt.admin(admin.getId())));

    // then
    asBob
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error").value("BOOKING_NOT_FOUND"));
    asOwner.andExpect(status().isOk()).andExpect(jsonPath("$.id").value(alices.getId()));
    asAdmin.andExpect(status().isOk()).andExpect(jsonPath("$.userId").value(alice.getId()));
  }

  private static User user(String username, Role role) {
    User user = new User();
    user.setUsername(username);
    user.setPassword("$2a$10$hash");
    user.setRole(role);
    return user;
  }

  private static Booking booking(User user, BookingStatus status) {
    Booking booking = new Booking();
    booking.setUserId(user.getId());
    booking.setRoomId(1L);
    booking.setStartDate(LocalDate.parse("2026-11-07"));
    booking.setEndDate(LocalDate.parse("2026-11-10"));
    booking.setStatus(status);
    booking.setRequestId(UUID.randomUUID());
    return booking;
  }
}
