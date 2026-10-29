# ADR-006. Сборка: multi-module Maven, Boot 3.5.16 + Cloud 2025.0.3, Java 17

**Статус:** принято (подтверждено спайками сборки) · **Критерии:** 10, 11, 14

## Контекст
- ТЗ рекомендует Java 17+, Spring Boot 3.5.x, Spring Cloud по BOM.
- Факт 2026-10-23: start.spring.io **больше не предлагает Boot 3.5.x** (только 4.0.9+);
  в Maven Central есть `spring-boot-dependencies` 3.5.16 и `spring-cloud-dependencies` 2025.0.3
  (последние патчи линий) (по `maven-metadata.xml`).
- Релиз-трейн для Boot 3.5 — 2025.0.x Northfields (курс, модуль 6); совместимость подтверждена
  таблицей spring.io/projects/spring-cloud. Там же 2025.0.x помечен как
  **end of life**: патчей безопасности больше нет. Для учебного проекта и по ТЗ приемлемо;
  в README оговорено.
- В BOM 2025.0.3: Gateway 4.3.5, OpenFeign 4.3.3, CircuitBreaker 3.3.3 (Resilience4J 2.2.0);
  Boot 3.5.16 → Spring Framework 6.2.19, Micrometer Tracing 1.5.12 (по содержимому BOM).
- Локально: Java 21.0.9, Maven, Docker.

## Решение
- Один репозиторий, родительский `pom.xml` (packaging `pom`), модули: `eureka-server`,
  `gateway`, `hotel-service`, `booking-service`. Каркас пишется руками, не через Initializr.
- Родитель — `spring-boot-starter-parent:3.5.16`; в `dependencyManagement` импорт BOM
  `spring-cloud-dependencies:2025.0.3`.
- **Java 17 как target** (`java.version=17` → `maven.compiler.release=17`), локально собирается JDK 21. Возможности 18+ не используем. Причина — проверяющий может иметь только JDK 17 (минимум ТЗ). `groupId` — `ru.mifi.hotelbooking`.
- Lombok + MapStruct через `annotationProcessorPaths` в порядке: lombok →
  lombok-mapstruct-binding → mapstruct-processor.
- Spotless (google-java-format) — `spotless:check` привязан к `verify`: неотформатированный
  код не собирается (критерий 11 «единый форматтер/линтер»).
- Порты: Eureka 8761 (курс, модуль 6), Gateway 8080, Hotel 8081, Booking 8082.
- Gateway: `spring-cloud-starter-gateway-server-webflux` (курс, модуль 6).
- OpenAPI: springdoc-openapi (webmvc-ui в сервисах, webflux-ui в Gateway), версия 2.8.17 —
  совместима с Boot 3.5.
- **Общего кода между модулями нет.** Короткие копии в каждом сервисе — осознанно: `ErrorDto`,
  `FieldErrorDto`, `PageResponse`, сборка тела ошибки (`ErrorDtos`), `SecurityErrorHandler`, белый
  список полей сортировки, конвертер claim `roles` → `ROLE_*`, проверка `iss`, `OpenApiConfig`,
  `ClockConfig`; в тестах — `TestJwtKeys`, `PublicKeyFingerprintTest`. Причины: каждый сервис владеет
  своим контрактом ошибок и меняет его независимо; Gateway на WebFlux не может использовать
  servlet-код сервисов; копии по 5–40 строк, а общий модуль связал бы релизы и сборку всех сервисов.

## Проверено в спайке
- [x] `mvn verify` с Boot 3.5.16 + Cloud 2025.0.3 проходит; план Б — Cloud 2025.0.2
      (локально, 23.10: JDK 17.0.16 и 21.0.9, clean verify без кэша Spotless — BUILD SUCCESS)
- [x] Eureka/Gateway стартуют без конфликтов версий (`contextLoads`, Gateway 4.3.5 из BOM).
      OpenFeign подключён позже, вместе с клиентом Hotel.
- [x] закреплено в `pom.xml`: spotless-maven-plugin 3.10.4, **google-java-format 1.28.0**,
      MapStruct 1.6.3, lombok-mapstruct-binding 0.2.0, Lombok 1.18.46 (из Boot BOM, `${lombok.version}`).
      **google-java-format ≤ 1.28.0 — жёсткое ограничение Java 17**: 1.29+ собраны под Java 21
      (class major 65), Spotless на JVM 17 падает: «You are running Spotless on JVM 17, which limits
      you to google-java-format 1.28.0». Не поднимать версию, пока target — Java 17.
- [x] springdoc — 2.8.17, свойство `springdoc.version` в `pom.xml` Gateway, Hotel и Booking.

## Отклонено
- Boot 4.x (последний на Initializr) — ТЗ явно рекомендует 3.5.x; курс и лекции на 3.x.
- Четыре независимых проекта — нет общей сборки одной командой и общих версий.
- Общий модуль `common` с DTO ошибок и security-утилитами — см. «Общего кода между модулями нет».
