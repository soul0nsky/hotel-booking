# eureka-server — реестр сервисов

Netflix Eureka Server: Gateway, Hotel и Booking регистрируются в нём под именами `gateway`,
`hotel-service`, `booking-service` и находят друг друга по имени (`lb://hotel-service` в маршрутах
Gateway, `@FeignClient(name = "hotel-service")` в Booking). Адреса и порты в конфигурации
сервисов не прописываются.

- **Порт:** 8761. Панель со списком инстансов — `http://localhost:8761`.
- **Код:** один класс `ru.mifi.hotelbooking.eureka.EurekaServerApplication`
  (`@EnableEurekaServer`).
- **Зависимость:** `spring-cloud-starter-netflix-eureka-server` (версия из BOM Spring Cloud 2025.0.3).

## Конфигурация (`src/main/resources/application.yml`)

| Свойство | Значение | Зачем |
|---|---|---|
| `server.port` | `8761` | стандартный порт Eureka |
| `spring.application.name` | `eureka-server` | |
| `eureka.client.register-with-eureka` | `false` | сервер не регистрирует сам себя |
| `eureka.client.fetch-registry` | `false` | и не читает реестр — он единственный узел |

Клиенты находят сервер по `eureka.client.service-url.defaultZone: http://localhost:8761/eureka`
в своих `application.yml`.

## Запуск и проверка

```bash
mvn -pl eureka-server spring-boot:run
# или
java -jar eureka-server/target/eureka-server-0.0.1-SNAPSHOT.jar
```

Запускается первым. После старта остальных модулей на панели появляются `GATEWAY`,
`HOTEL-SERVICE`, `BOOKING-SERVICE` со статусом UP; то же в JSON:

```bash
curl -s -H 'Accept: application/json' localhost:8761/eureka/apps | jq '[.applications.application[].name]'
```

Тест: `mvn -pl eureka-server verify` — `EurekaServerApplicationTest` поднимает контекст.

Остальные модули не зависят от Eureka при старте, но без неё Gateway отвечает
`503 SERVICE_UNAVAILABLE`, а Booking не может вызвать Hotel (`503 HOTEL_UNAVAILABLE`).
Тесты сервисов Eureka не используют (`eureka.client.enabled=false`).
