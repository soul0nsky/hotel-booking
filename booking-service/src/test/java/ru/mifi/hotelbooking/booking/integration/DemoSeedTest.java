package ru.mifi.hotelbooking.booking.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import ru.mifi.hotelbooking.booking.entity.Booking;
import ru.mifi.hotelbooking.booking.entity.BookingStatus;
import ru.mifi.hotelbooking.booking.entity.Role;
import ru.mifi.hotelbooking.booking.entity.User;
import ru.mifi.hotelbooking.booking.repository.BookingRepository;
import ru.mifi.hotelbooking.booking.repository.UserRepository;

/**
 * Единственный тест на профиле demo (ADR-009): сиды грузятся и согласованы с docs/database.md
 * §«Демо-данные». Своя БД, чтобы сиды не попали в контексты профиля test.
 */
@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:booking-demo-test;DB_CLOSE_DELAY=-1",
      "eureka.client.enabled=false"
    })
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class DemoSeedTest {

  @Autowired private UserRepository userRepository;
  @Autowired private BookingRepository bookingRepository;
  @Autowired private PasswordEncoder passwordEncoder;
  @Autowired private Clock clock;
  @Autowired private MockMvc mockMvc;
  @Autowired private JwtDecoder jwtDecoder;

  @Test
  @DisplayName("Сиды: admin, user1, user2 с паролями из README")
  void seeds_usersMatchReadmePasswords() {
    // given
    User admin = userRepository.findByUsername("admin").orElseThrow();
    User user1 = userRepository.findByUsername("user1").orElseThrow();
    User user2 = userRepository.findByUsername("user2").orElseThrow();

    // when
    boolean adminMatches = passwordEncoder.matches("admin12345", admin.getPassword());
    boolean user1Matches = passwordEncoder.matches("user12345", user1.getPassword());
    boolean user2Matches = passwordEncoder.matches("user12345", user2.getPassword());

    // then
    assertThat(userRepository.count()).isEqualTo(3);
    assertThat(admin.getId()).isEqualTo(1L);
    assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
    assertThat(user1.getRole()).isEqualTo(Role.USER);
    assertThat(List.of(adminMatches, user1Matches, user2Matches)).containsOnly(true);
  }

  @Test
  @DisplayName("Сиды: 9 броней по таблице демо-данных, даты от дня запуска")
  void seeds_bookingsMatchContractTable() {
    // given: день запуска восстановлен из сидов (бронь 7 начинается через 20 дней) — полночь между
    // стартом контекста и тестом не сдвигает даты
    LocalDate seedDay = bookingRepository.findById(7L).orElseThrow().getStartDate().minusDays(20);

    // when
    List<Booking> bookings = bookingRepository.findAll();

    // then
    assertThat(bookings).hasSize(9);
    assertThat(bookings)
        .filteredOn(b -> b.getUserId() == 2L)
        .extracting(Booking::getId)
        .containsExactlyInAnyOrder(1L, 2L, 5L, 7L, 9L);
    Booking cancelled = bookingRepository.findById(8L).orElseThrow();
    assertThat(cancelled.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    assertThat(cancelled.isHotelReleased()).isTrue();
    Booking past = bookingRepository.findById(1L).orElseThrow();
    LocalDate today = LocalDate.now(clock);
    assertThat(seedDay).isBetween(today.minusDays(1), today);
    assertThat(past.getStartDate()).isEqualTo(seedDay.minusDays(20));
    assertThat(past.getRequestId()).hasToString("00000000-0000-0000-0000-000000000001");
    assertThat(bookings)
        .filteredOn(b -> b.getId() != 8L)
        .allSatisfy(
            b -> {
              assertThat(b.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
              assertThat(b.isHotelReleased()).isFalse();
            });
  }

  @Test
  @Transactional
  @DisplayName("После сидов identity сдвинут: новый пользователь получает id 100")
  void seeds_identityRestartedAt100() {
    // given
    User user = new User();
    user.setUsername("newcomer");
    user.setPassword(passwordEncoder.encode("secret123"));
    user.setRole(Role.USER);

    // when
    User saved = userRepository.saveAndFlush(user);

    // then
    assertThat(saved.getId()).isGreaterThanOrEqualTo(100L);
  }

  @Test
  @DisplayName("Вход admin/admin12345 на сидах — токен с roles=[ADMIN] и uid=1")
  void login_seedAdmin_returnsAdminTokenWithUid1() throws Exception {
    // given
    String body = "{\"username\":\"admin\",\"password\":\"admin12345\"}";

    // when
    String response =
        mockMvc
            .perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    // then
    Jwt jwt = jwtDecoder.decode(JsonPath.read(response, "$.accessToken"));
    assertThat(jwt.getSubject()).isEqualTo("admin");
    assertThat(jwt.getClaimAsStringList("roles")).containsExactly("ADMIN");
    assertThat(jwt.<Number>getClaim("uid").longValue()).isEqualTo(1L);
  }

  @Test
  @DisplayName("/v3/api-docs описывает все эндпойнты и схему bearerAuth")
  void apiDocs_listsAllEndpoints() throws Exception {
    // given
    var request = get("/v3/api-docs").with(jwt());

    // when
    var result = mockMvc.perform(request);

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paths['/api/users'].get").exists())
        .andExpect(jsonPath("$.paths['/api/users'].post").exists())
        .andExpect(jsonPath("$.paths['/api/users/{id}'].get").exists())
        .andExpect(jsonPath("$.paths['/api/users/{id}'].patch").exists())
        .andExpect(jsonPath("$.paths['/api/users/{id}'].delete").exists())
        .andExpect(jsonPath("$.paths['/api/bookings'].get").exists())
        .andExpect(jsonPath("$.paths['/api/bookings/{id}'].get").exists())
        .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"));
  }
}
