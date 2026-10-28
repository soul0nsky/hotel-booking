package ru.mifi.hotelbooking.booking.config;

import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Configuration;
import ru.mifi.hotelbooking.booking.client.HotelClient;

/** Не на классе приложения: иначе {@code @WebMvcTest}-срезы тоже поднимали бы Feign-клиенты. */
@Configuration
@EnableFeignClients(basePackageClasses = HotelClient.class)
public class FeignConfig {}
