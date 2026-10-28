package ru.mifi.hotelbooking.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class InternalPathBlockFilterTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/api/rooms/1/release",
        "/api/rooms/1/release/",
        "/api/rooms//1/release",
        "/api/rooms/1//release",
        "//api/rooms/1/release",
        "/api/rooms/1/RELEASE",
        "/api/rooms/1/Confirm-Availability",
        "/api/rooms/1/confirm-availability",
        "/api/rooms/1/./release",
        "/api/rooms/1/x/../release",
        "/api/rooms/1/release;jsessionid=a",
        "/api/rooms/1%2Frelease",
        "/api/rooms/1/%72elease",
        "/api/rooms/%2e%2e/rooms/1/release",
        "/api/rooms/1/release%zz",
        "/api/hotels/%zz"
      })
  @DisplayName(
      "Нормализация ловит регистр, слэши, точки, ;-параметры, %-кодировку; битая кодировка — отказ")
  void isInternalPath_internalVariant_returnsTrue(String path) {
    // given — путь из параметра

    // when
    boolean blocked = InternalPathBlockFilter.isInternalPath(path);

    // then
    assertThat(blocked).isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/api/rooms",
        "/api/rooms/1",
        "/api/rooms/recommend",
        "/api/rooms/1/release/extra",
        "/api/hotels/1/release",
        "/api/hotels/ping",
        "/api/bookings/ping"
      })
  @DisplayName("Публичные пути и похожие, но не INTERNAL, не блокируются")
  void isInternalPath_publicPath_returnsFalse(String path) {
    // given — путь из параметра

    // when
    boolean blocked = InternalPathBlockFilter.isInternalPath(path);

    // then
    assertThat(blocked).isFalse();
  }
}
