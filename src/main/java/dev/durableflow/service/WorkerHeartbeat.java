package dev.durableflow.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Component
public class WorkerHeartbeat {
    private static final Logger logger = LoggerFactory.getLogger(WorkerHeartbeat.class);

    private final StringRedisTemplate redisTemplate;
    private final String workerId = UUID.randomUUID().toString();

    public WorkerHeartbeat(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Scheduled(fixedRateString = "${engine.heartbeat-delay-ms:10000}")
    public void refresh() {
        try {
            redisTemplate.opsForValue().set("workflow-engine:workers:" + workerId, Instant.now().toString(), Duration.ofSeconds(30));
        } catch (DataAccessException exception) {
            logger.warn("Worker heartbeat could not be written to Redis", exception);
        }
    }
}