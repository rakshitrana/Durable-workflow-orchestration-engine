package dev.durableflow.service;

import dev.durableflow.domain.WorkflowEvent;
import dev.durableflow.repository.OutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class OutboxPublisher {
    private static final Logger logger = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final String topic;

    public OutboxPublisher(
            OutboxRepository outboxRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${engine.events-topic:workflow.events}") String topic) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.topic = topic;
    }

    @Scheduled(fixedDelayString = "${engine.outbox-poll-delay-ms:1000}")
    public void publishPending() {
        for (WorkflowEvent event : outboxRepository.findTop100ByPublishedAtIsNullOrderByCreatedAtAsc()) {
            kafkaTemplate.send(topic, event.workflowId.toString(), event.payload.toString())
                    .whenComplete((result, error) -> {
                        if (error != null) {
                            logger.warn("Outbox event {} will be retried", event.id, error);
                        } else {
                            outboxRepository.markPublished(event.id, Instant.now());
                        }
                    });
        }
    }
}