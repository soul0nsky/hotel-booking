package ru.mifi.hotelbooking.booking.config;

import feign.RequestInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import ru.mifi.hotelbooking.booking.security.ServiceTokenProvider;

/**
 * Конфигурация только клиента {@code hotel-service}: без {@code @Configuration}, иначе интерцептор
 * попал бы в общий контекст и ко всем Feign-клиентам.
 */
public class HotelFeignConfig {

  /** Сервисный токен — ко всем вызовам Hotel (confirm, release, recommend), ADR-003. */
  @Bean
  public RequestInterceptor serviceTokenInterceptor(ServiceTokenProvider serviceTokenProvider) {
    return template ->
        template.header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceTokenProvider.token());
  }
}
