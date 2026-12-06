package dev.durableflow.domain;

public enum WorkflowState {
    QUEUED,
    RUNNING,
    RETRY_WAIT,
    COMPENSATING,
    SUCCEEDED,
    FAILED,
    COMPENSATION_FAILED
}