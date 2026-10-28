package ru.mifi.hotelbooking.hotel;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "eureka.client.enabled=false")
class HotelServiceApplicationTest {

  @Test
  void contextLoads() {}
}
