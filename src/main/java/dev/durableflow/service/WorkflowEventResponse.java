package dev.durableflow.service;

import dev.durableflow.domain.WorkflowEvent;

import java.time.Instant;
import java.util.UUID;

public record WorkflowEventResponse(
        UUID id,
        UUID workflowId,
        String eventType,
        String payload,
        Instant createdAt,
        Instant publishedAt) {

    public static WorkflowEventResponse from(WorkflowEvent event) {
        return new WorkflowEventResponse(
                event.id,
                event.workflowId,
                event.eventType,
                event.payload == null ? null : event.payload.toString(),
                event.createdAt,
                event.publishedAt);
    }
}
