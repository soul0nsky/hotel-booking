package ru.mifi.hotelbooking.booking.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

@ConfigurationProperties("hotelbooking.security.jwt")
public record JwtProperties(String issuer, Resource privateKeyLocation, Duration ttl) {}
