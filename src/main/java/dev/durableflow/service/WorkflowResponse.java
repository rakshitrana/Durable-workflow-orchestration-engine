package dev.durableflow.service;

import dev.durableflow.domain.WorkflowInstance;
import dev.durableflow.domain.WorkflowState;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record WorkflowResponse(
        UUID id,
        String name,
        WorkflowState state,
        int currentStep,
        int attempts,
        Map<String, Object> context,
        String lastError,
        Instant createdAt,
        Instant updatedAt) {

    public static WorkflowResponse from(WorkflowInstance workflow, Map<String, Object> context) {
        return new WorkflowResponse(
                workflow.id,
                workflow.name,
                workflow.state,
                workflow.currentStep,
                workflow.attempts,
                context,
                workflow.lastError,
                workflow.createdAt,
                workflow.updatedAt);
    }
}