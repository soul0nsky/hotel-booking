package ru.mifi.hotelbooking.hotel.integration;

import static org.hamcrest.Matchers.hasKey;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiDocsIntegrationTest {

  @Autowired private MockMvc mockMvc;

  @Test
  @DisplayName(
      "/v3/api-docs описывает все эндпойнты Hotel, включая INTERNAL и статистику, и схему bearerAuth")
  void apiDocs_listsAllEndpointsAndBearerScheme() throws Exception {
    // when
    // без токена: security.md открывает спецификацию для агрегатора Swagger на Gateway
    var result = mockMvc.perform(get("/v3/api-docs"));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paths['/api/hotels']", hasKey("get")))
        .andExpect(jsonPath("$.paths['/api/hotels']", hasKey("post")))
        .andExpect(jsonPath("$.paths['/api/hotels/{id}']", hasKey("get")))
        .andExpect(jsonPath("$.paths['/api/hotels/{id}']", hasKey("patch")))
        .andExpect(jsonPath("$.paths['/api/hotels/{id}']", hasKey("delete")))
        .andExpect(jsonPath("$.paths['/api/rooms']", hasKey("get")))
        .andExpect(jsonPath("$.paths['/api/rooms']", hasKey("post")))
        .andExpect(jsonPath("$.paths['/api/rooms/{id}']", hasKey("get")))
        .andExpect(jsonPath("$.paths['/api/rooms/{id}']", hasKey("patch")))
        .andExpect(jsonPath("$.paths['/api/rooms/{id}']", hasKey("delete")))
        .andExpect(jsonPath("$.paths['/api/rooms/recommend']", hasKey("get")))
        .andExpect(jsonPath("$.paths['/api/rooms/{id}'].delete.responses", hasKey("409")))
        .andExpect(jsonPath("$.paths['/api/rooms/{id}/confirm-availability']", hasKey("post")))
        .andExpect(
            jsonPath(
                "$.paths['/api/rooms/{id}/confirm-availability'].post.responses", hasKey("503")))
        .andExpect(jsonPath("$.paths['/api/rooms/{id}/release']", hasKey("post")))
        .andExpect(jsonPath("$.paths['/api/hotels/{id}/stats']", hasKey("get")))
        .andExpect(jsonPath("$.paths['/api/hotels/stats']", hasKey("get")))
        .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"));
  }
}
