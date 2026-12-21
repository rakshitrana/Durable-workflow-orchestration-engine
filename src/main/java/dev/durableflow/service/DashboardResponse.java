package dev.durableflow.service;

import dev.durableflow.domain.WorkflowState;

import java.util.Map;

public record DashboardResponse(
        int totalWorkflows,
        Map<WorkflowState, Long> stateCounts,
        long publishedEvents,
        long pendingEvents) {
}
