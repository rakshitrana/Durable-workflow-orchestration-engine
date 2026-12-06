package dev.durableflow.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "engine")
public record EngineProperties(
        String eventsTopic,
        long pollDelayMs,
        long outboxPollDelayMs,
        long heartbeatDelayMs) {
}