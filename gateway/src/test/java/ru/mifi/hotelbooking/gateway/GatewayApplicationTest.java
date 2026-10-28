package ru.mifi.hotelbooking.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "eureka.client.enabled=false")
@ActiveProfiles("test")
class GatewayApplicationTest {

  @Test
  void contextLoads() {}
}
