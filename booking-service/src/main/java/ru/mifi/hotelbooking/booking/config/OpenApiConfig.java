package ru.mifi.hotelbooking.booking.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import ru.mifi.hotelbooking.booking.security.AuthenticatedUser;

@Configuration
public class OpenApiConfig {

  static final String BEARER_AUTH = "bearerAuth";

  static {
    // Заполняется из токена, а не из запроса — в документации это не параметр.
    SpringDocUtils.getConfig().addRequestWrapperToIgnore(AuthenticatedUser.class);
  }

  @Bean
  public OpenAPI bookingOpenApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("Booking Service API")
                .version("v1")
                .description("Пользователи и бронирования номеров"))
        .components(
            new Components()
                .addSecuritySchemes(
                    BEARER_AUTH,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")))
        .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
  }
}
