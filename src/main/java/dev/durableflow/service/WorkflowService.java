package dev.durableflow.service;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import dev.durableflow.domain.CompletedStep;
import dev.durableflow.domain.StepSpec;
import dev.durableflow.domain.WorkflowEvent;
import dev.durableflow.domain.WorkflowInstance;
import dev.durableflow.domain.WorkflowRequest;
import dev.durableflow.domain.WorkflowState;
import dev.durableflow.repository.OutboxRepository;
import dev.durableflow.repository.WorkflowRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class WorkflowService {
    private static final TypeReference<List<StepSpec>> STEPS_TYPE = new TypeReference<>() { };
    private static final TypeReference<List<CompletedStep>> COMPLETED_TYPE = new TypeReference<>() { };
    private static final TypeReference<Map<String, Object>> CONTEXT_TYPE = new TypeReference<>() { };

    private final WorkflowRepository workflowRepository;
    private final OutboxRepository outboxRepository;
    private final StepHandlerRegistry handlerRegistry;
    private final ObjectMapper objectMapper;

    public WorkflowService(
            WorkflowRepository workflowRepository,
            OutboxRepository outboxRepository,
            StepHandlerRegistry handlerRegistry,
            ObjectMapper objectMapper) {
        this.workflowRepository = workflowRepository;
        this.outboxRepository = outboxRepository;
        this.handlerRegistry = handlerRegistry;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public WorkflowResponse create(String idempotencyKey, WorkflowRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 200) {
            throw new IllegalArgumentException("Idempotency-Key must contain 1 to 200 characters");
        }
        String requestHash = requestHash(request);
        Optional<WorkflowInstance> existing = workflowRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            if (!requestHash.equals(existing.get().requestHash)) {
                throw new IdempotencyConflictException(idempotencyKey);
            }
            return response(existing.get());
        }
        request.steps().forEach(step -> {
            handlerRegistry.require(step.type());
            if (step.compensation() != null) {
                handlerRegistry.require(step.compensation().type());
            }
        });

        WorkflowInstance workflow = new WorkflowInstance();
        workflow.id = UUID.randomUUID();
        workflow.idempotencyKey = idempotencyKey;
        workflow.name = request.name();
        workflow.definitionJson = writeJson(request.steps());
        workflow.contextJson = writeJson(new HashMap<>(request.context()));
        workflow.completedStepsJson = writeJson(List.of());
        workflow.state = WorkflowState.QUEUED;
        workflow.currentStep = 0;
        workflow.attempts = 0;
        workflow.compensationIndex = -1;
        workflow.compensationFailed = false;
        workflow.leaseToken = UUID.randomUUID();
        workflow.leaseUntil = Instant.now().plusSeconds(30);
        workflow.requestHash = requestHash;
        workflow.leaseVersion = 0;
        workflow.compensationAttempts = 0;
        workflowRepository.saveAndFlush(workflow);
        addEvent(workflow, "WORKFLOW_ACCEPTED");
        return response(workflow);
    }

    @Transactional(readOnly = true)
    public WorkflowResponse get(UUID id) {
        WorkflowInstance workflow = workflowRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Workflow not found: " + id));
        return response(workflow);
    }

    @Transactional
    public Optional<Claim> claimNext() {
        Instant now = Instant.now();
        List<WorkflowInstance> candidates = workflowRepository.findClaimableNative(now);
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        WorkflowInstance workflow = candidates.get(0);
        UUID leaseToken = UUID.randomUUID();
        Instant leaseUntil = now.plusSeconds(30);
        int claimed = workflowRepository.claimLeaseNative(workflow.id, leaseToken, leaseUntil, now);
        if (claimed != 1) {
            return Optional.empty();
        }
        return Optional.of(new Claim(workflow.id, leaseToken, workflow.leaseVersion + 1));
    }

    @Transactional
    public void executeClaim(Claim claim) {
        WorkflowInstance workflow = workflowRepository.findById(claim.workflowId())
                .orElseThrow(() -> new EntityNotFoundException("Workflow not found: " + claim.workflowId()));
        if (!claim.leaseToken().equals(workflow.leaseToken)
                || claim.leaseVersion() != workflow.leaseVersion) {
            return;
        }
        if (workflow.state == WorkflowState.COMPENSATING) {
            executeCompensation(claim, workflow);
        } else if (workflow.state == WorkflowState.RUNNING) {
            executeStep(claim, workflow);
        }
    }

    private void executeStep(Claim claim, WorkflowInstance workflow) {
        List<StepSpec> steps = readJson(workflow.definitionJson, STEPS_TYPE);
        Map<String, Object> context = readJson(workflow.contextJson, CONTEXT_TYPE);
        StepSpec step = steps.get(workflow.currentStep);
        try {
            Map<String, Object> result = handlerRegistry.require(step.type()).execute(
                    step.input(), context, workflow.id + ":" + step.name());
            commitStepSuccess(claim, step, context, result);
        } catch (Exception exception) {
            commitStepFailure(claim, step, exception);
        }
    }

    @Transactional
    protected void commitStepSuccess(Claim claim, StepSpec step, Map<String, Object> context, Map<String, Object> result) {
        WorkflowInstance workflow = workflowRepository.findById(claim.workflowId())
                .orElseThrow(() -> new EntityNotFoundException("Workflow not found: " + claim.workflowId()));
        if (!claim.leaseToken().equals(workflow.leaseToken)
                || claim.leaseVersion() != workflow.leaseVersion) {
            return;
        }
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
    protected void commitStepFailure(Claim claim, StepSpec step, Exception exception) {
        WorkflowInstance workflow = workflowRepository.findById(claim.workflowId())
                .orElseThrow(() -> new EntityNotFoundException("Workflow not found: " + claim.workflowId()));
        if (!claim.leaseToken().equals(workflow.leaseToken)
                || claim.leaseVersion() != workflow.leaseVersion) {
            return;
        }
        List<CompletedStep> completed = readJson(workflow.completedStepsJson, COMPLETED_TYPE);
        handleStepFailure(workflow, step, completed, exception);
    }

    private void handleStepFailure(WorkflowInstance workflow, StepSpec step, List<CompletedStep> completed, Exception exception) {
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
        workflow.nextAttemptAt = null;
        workflow.compensationIndex = completed.size() - 1;
        workflow.state = completed.isEmpty() ? WorkflowState.FAILED : WorkflowState.COMPENSATING;
        addEvent(workflow, completed.isEmpty() ? "WORKFLOW_FAILED" : "COMPENSATION_STARTED");
    }

    private void executeCompensation(Claim claim, WorkflowInstance workflow) {
        List<CompletedStep> completed = readJson(workflow.completedStepsJson, COMPLETED_TYPE);
        Map<String, Object> context = readJson(workflow.contextJson, CONTEXT_TYPE);
        if (workflow.compensationIndex < 0) {
            commitCompensationFinished(claim);
            return;
        }
        CompletedStep completedStep = completed.get(workflow.compensationIndex);
        if (completedStep.step().compensation() == null) {
            commitCompensationSuccess(claim, context, null);
            return;
        }
        var compensation = completedStep.step().compensation();
        try {
            Map<String, Object> result = handlerRegistry.require(compensation.type()).execute(
                    compensation.input(), context,
                    workflow.id + ":" + completedStep.step().name() + ":compensate");
            commitCompensationSuccess(claim, context, result);
        } catch (Exception exception) {
            commitCompensationFailure(claim, exception);
        }
    }

    @Transactional
    protected void commitCompensationSuccess(Claim claim, Map<String, Object> context, Map<String, Object> result) {
        WorkflowInstance workflow = workflowRepository.findById(claim.workflowId())
                .orElseThrow(() -> new EntityNotFoundException("Workflow not found: " + claim.workflowId()));
        if (!claim.leaseToken().equals(workflow.leaseToken)
                || claim.leaseVersion() != workflow.leaseVersion) {
            return;
        }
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
    protected void commitCompensationFailure(Claim claim, Exception exception) {
        WorkflowInstance workflow = workflowRepository.findById(claim.workflowId())
                .orElseThrow(() -> new EntityNotFoundException("Workflow not found: " + claim.workflowId()));
        if (!claim.leaseToken().equals(workflow.leaseToken)
                || claim.leaseVersion() != workflow.leaseVersion) {
            return;
        }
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
    protected void commitCompensationFinished(Claim claim) {
        WorkflowInstance workflow = workflowRepository.findById(claim.workflowId())
                .orElseThrow(() -> new EntityNotFoundException("Workflow not found: " + claim.workflowId()));
        if (!claim.leaseToken().equals(workflow.leaseToken)
                || claim.leaseVersion() != workflow.leaseVersion) {
            return;
        }
        finishCompensation(workflow);
    }

    private void finishCompensation(WorkflowInstance workflow) {
        workflow.state = workflow.compensationFailed ? WorkflowState.COMPENSATION_FAILED : WorkflowState.FAILED;
        clearLease(workflow);
        addEvent(workflow, workflow.compensationFailed ? "COMPENSATION_FAILED" : "WORKFLOW_FAILED");
    }

    private void addEvent(WorkflowInstance workflow, String eventType) {
        WorkflowEvent event = new WorkflowEvent();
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

    private WorkflowResponse response(WorkflowInstance workflow) {
        return WorkflowResponse.from(workflow, readJson(workflow.contextJson, CONTEXT_TYPE));
    }

    private void clearLease(WorkflowInstance workflow) {
        workflow.leaseUntil = null;
        workflow.leaseToken = null;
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

    private String requestHash(WorkflowRequest request) {
        try {
            Map<String, Object> canonical = Map.of(
                    "name", request.name(),
                    "steps", request.steps(),
                    "context", request.context());
            byte[] canonicalBytes = objectMapper.writeValueAsBytes(canonical);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonicalBytes);
            return HexFormat.of().formatHex(digest);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not calculate workflow idempotency payload", exception);
        }
    }

    public record Claim(UUID workflowId, UUID leaseToken, long leaseVersion) { }
}