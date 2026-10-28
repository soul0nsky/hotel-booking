package ru.mifi.hotelbooking.booking.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import ru.mifi.hotelbooking.booking.config.JwtConfig;
import ru.mifi.hotelbooking.booking.config.JwtProperties;

class ServiceTokenProviderTest {

  private static final Instant T0 = Instant.parse("2026-10-28T12:00:00Z");

  private final MutableClock clock = new MutableClock(T0);
  private ServiceTokenProvider provider;

  @BeforeEach
  void setUp() throws IOException, GeneralSecurityException {
    JwtProperties properties =
        new JwtProperties(
            "booking-service", new ClassPathResource("keys/dev-private.pem"), Duration.ofHours(1));
    provider = new ServiceTokenProvider(new JwtConfig().jwtEncoder(properties), properties, clock);
  }

  @Test
  @DisplayName("Токен кэшируется до exp − 30 с (270 с после выпуска)")
  void token_beforeRefreshPoint_returnsCached() {
    // given
    String first = provider.token();
    clock.advance(Duration.ofSeconds(269));

    // when
    String second = provider.token();

    // then
    assertThat(second).isEqualTo(first);
  }

  @Test
  @DisplayName("За 30 с до истечения токен перевыпускается")
  void token_atRefreshPoint_issuesNew() {
    // given
    String first = provider.token();
    clock.advance(Duration.ofSeconds(270));

    // when
    String second = provider.token();

    // then
    assertThat(second).isNotEqualTo(first);
    assertThat(provider.token()).isEqualTo(second);
  }

  private static final class MutableClock extends Clock {

    private Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    void advance(Duration duration) {
      now = now.plus(duration);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
