package ru.mifi.hotelbooking.booking.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Reaper зависших броней (ADR-004).
 *
 * @param enabled включает {@code @Scheduled}; в тестах {@code false}, метод вызывается напрямую
 * @param interval пауза между проходами
 * @param pendingTimeout PENDING без изменений дольше этого считается зависшим
 */
@ConfigurationProperties("booking.reaper")
public record ReaperProperties(
    boolean enabled,
    @DefaultValue("30s") Duration interval,
    @DefaultValue("1m") Duration pendingTimeout) {}
