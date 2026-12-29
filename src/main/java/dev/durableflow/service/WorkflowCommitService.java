package dev.durableflow.service;

import dev.durableflow.domain.CompletedStep;
import dev.durableflow.domain.StepSpec;
import dev.durableflow.domain.WorkflowInstance;
import dev.durableflow.domain.WorkflowState;
import dev.durableflow.repository.OutboxRepository;
import dev.durableflow.repository.WorkflowRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class WorkflowCommitService {
    private static final TypeReference<List<StepSpec>> STEPS_TYPE = new TypeReference<>() { };
    private static final TypeReference<List<CompletedStep>> COMPLETED_TYPE = new TypeReference<>() { };

    private final WorkflowRepository workflowRepository;
    private final OutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public WorkflowCommitService(WorkflowRepository workflowRepository,
                                 OutboxRepository outboxRepository,
                                 ObjectMapper objectMapper) {
        this.workflowRepository = workflowRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void commitStepSuccess(WorkflowService.Claim claim, StepSpec step,
                                  Map<String, Object> context, Map<String, Object> result) {
        WorkflowInstance workflow = findFenced(claim);
        if (workflow == null) return;

        List<CompletedStep> completed = readJson(workflow.completedStepsJson, COMPLETED_TYPE);
        completed.add(new CompletedStep(step, result));
        workflow.currentStep++;
        workflow.attempts = 0;
        workflow.contextJson = writeJson(context);
        workflow.completedStepsJson = writeJson(completed);
        clearLease(workflow);

        if (workflow.currentStep == readJson(workflow.definitionJson, STEPS_TYPE).size()) {
            workflow.state = WorkflowState.SUCCEEDED;
            addEvent(workflow, "WORKFLOW_SUCCEEDED");
        } else {
            workflow.state = WorkflowState.QUEUED;
            addEvent(workflow, "STEP_SUCCEEDED");
        }
    }

    @Transactional
    public void commitStepFailure(WorkflowService.Claim claim, StepSpec step, Exception exception) {
        WorkflowInstance workflow = findFenced(claim);
        if (workflow == null) return;

        workflow.attempts++;
        workflow.lastError = errorMessage(exception);
        clearLease(workflow);
        if (workflow.attempts < step.maxAttempts()) {
            Duration backoff = RetryPolicy.backoff(step.initialBackoffMillis(), workflow.attempts);
            workflow.state = WorkflowState.RETRY_WAIT;
            workflow.nextAttemptAt = Instant.now().plus(backoff);
            addEvent(workflow, "STEP_RETRY_SCHEDULED");
            return;
        }

        List<CompletedStep> completed = readJson(workflow.completedStepsJson, COMPLETED_TYPE);
        workflow.nextAttemptAt = null;
        workflow.compensationIndex = completed.size() - 1;
        workflow.state = completed.isEmpty() ? WorkflowState.FAILED : WorkflowState.COMPENSATING;
        addEvent(workflow, completed.isEmpty() ? "WORKFLOW_FAILED" : "COMPENSATION_STARTED");
    }

    @Transactional
    public void commitCompensationSuccess(WorkflowService.Claim claim,
                                          Map<String, Object> context) {
        WorkflowInstance workflow = findFenced(claim);
        if (workflow == null) return;

        workflow.compensationAttempts = 0;
        workflow.lastError = null;
        workflow.contextJson = writeJson(context);
        workflow.compensationIndex--;
        clearLease(workflow);
        if (workflow.compensationIndex < 0) {
            finishCompensation(workflow);
        } else {
            workflow.state = WorkflowState.COMPENSATING;
            addEvent(workflow, "COMPENSATION_STEP_FINISHED");
        }
    }

    @Transactional
    public void commitCompensationFailure(WorkflowService.Claim claim, Exception exception) {
        WorkflowInstance workflow = findFenced(claim);
        if (workflow == null) return;

        workflow.compensationAttempts++;
        workflow.lastError = errorMessage(exception);
        clearLease(workflow);
        if (workflow.compensationAttempts < 5) {
            Duration backoff = RetryPolicy.backoff(500L, workflow.compensationAttempts);
            workflow.nextAttemptAt = Instant.now().plus(backoff);
            workflow.state = WorkflowState.COMPENSATING;
            addEvent(workflow, "COMPENSATION_RETRY_SCHEDULED");
        } else {
            workflow.compensationFailed = true;
            finishCompensation(workflow);
        }
    }

    @Transactional
    public void commitCompensationFinished(WorkflowService.Claim claim) {
        WorkflowInstance workflow = findFenced(claim);
        if (workflow == null) return;
        finishCompensation(workflow);
    }

    private WorkflowInstance findFenced(WorkflowService.Claim claim) {
        WorkflowInstance workflow = workflowRepository.findById(claim.workflowId())
                .orElseThrow(() -> new EntityNotFoundException("Workflow not found: " + claim.workflowId()));
        if (!claim.leaseToken().equals(workflow.leaseToken)
                || claim.leaseVersion() != workflow.leaseVersion) {
            return null;
        }
        return workflow;
    }

    private void finishCompensation(WorkflowInstance workflow) {
        workflow.state = workflow.compensationFailed
                ? WorkflowState.COMPENSATION_FAILED
                : WorkflowState.FAILED;
        clearLease(workflow);
        addEvent(workflow, workflow.compensationFailed
                ? "COMPENSATION_FAILED"
                : "WORKFLOW_FAILED");
    }

    private void clearLease(WorkflowInstance workflow) {
        workflow.leaseUntil = null;
        workflow.leaseToken = null;
    }

    private void addEvent(WorkflowInstance workflow, String eventType) {
        dev.durableflow.domain.WorkflowEvent event = new dev.durableflow.domain.WorkflowEvent();
        event.id = UUID.randomUUID();
        event.workflowId = workflow.id;
        event.eventType = eventType;
        event.createdAt = Instant.now();
        event.payload = writeJson(Map.of(
                "eventId", event.id,
                "workflowId", workflow.id,
                "name", workflow.name,
                "state", workflow.state,
                "currentStep", workflow.currentStep,
                "occurredAt", event.createdAt));
        outboxRepository.save(event);
    }

    private String errorMessage(Exception exception) {
        String message = exception.getClass().getSimpleName() + ": " + exception.getMessage();
        return message.length() <= 2000 ? message : message.substring(0, 2000);
    }

    private tools.jackson.databind.JsonNode writeJson(Object value) {
        try {
            return objectMapper.valueToTree(value);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Could not serialize workflow state", exception);
        }
    }

    private <T> T readJson(tools.jackson.databind.JsonNode value, TypeReference<T> type) {
        try {
            return objectMapper.treeToValue(value, type);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Could not read persisted workflow state", exception);
        }
    }
}
