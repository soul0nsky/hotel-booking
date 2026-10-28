package ru.mifi.hotelbooking.booking;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "eureka.client.enabled=false")
class BookingServiceApplicationTest {

  @Test
  void contextLoads() {}
}
