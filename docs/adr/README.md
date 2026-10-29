# Архитектурные решения (ADR)

Каждый ADR фиксирует одно решение: контекст, что решили, последствия и отклонённые варианты.
Ссылки «ТЗ, раздел …» — на текст задания; краткие отметки вида `(:103)` в ADR-002…009 — место в
том же тексте; `module_06:145` — материалы курса; «критерии» — пункты рубрики оценки.

| ADR | Решение |
|---|---|
| [ADR-001](ADR-001-rest-paths.md) | RESTful-пути `/api/...` вместо примерных путей ТЗ, одинаковые на Gateway и в сервисах; таблица соответствия ТЗ → API |
| [ADR-002](ADR-002-jwt-rsa.md) | JWT RS256: выпускает только Booking приватным ключом, Gateway и все сервисы проверяют публичным (Resource Server) |
| [ADR-003](ADR-003-service-token.md) | INTERNAL-шаги саги Hotel доступны только сервисному токену Booking (роль SERVICE) и закрыты на Gateway (404) |
| [ADR-004](ADR-004-reservations-saga.md) | Занятость по датам ведёт Hotel (`room_reservations`, блокировка строки номера); идемпотентность, сага, автоподбор, отмена, reaper |
| [ADR-005](ADR-005-feign-resilience4j.md) | Booking → Hotel: OpenFeign + Resilience4J (тайм-ауты, Retry с backoff, CircuitBreaker; release — без breaker) |
| [ADR-006](ADR-006-build-stack.md) | Multi-module Maven, Spring Boot 3.5.16 + Spring Cloud 2025.0.3, target Java 17, Spotless |
| [ADR-007](ADR-007-times-booked.md) | `times_booked` = число ACTIVE-резерваций; рекомендации по `times_booked ASC, id ASC`; статистика загрузки |
| [ADR-008](ADR-008-tracing-logging.md) | Micrometer Tracing (W3C), `X-Trace-Id` в ответе, единый шаблон лога с traceId и `bookingId` |
| [ADR-009](ADR-009-schema-flyway-seeds.md) | Flyway + `ddl-auto=validate`; колонки ТЗ без переименований; сиды только в профиле `demo` |
