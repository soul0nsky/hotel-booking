package ru.mifi.hotelbooking.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "eureka.client.enabled=false")
class GatewayApplicationTest {

  @Test
  void contextLoads() {}
}
