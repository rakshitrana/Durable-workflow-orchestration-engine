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
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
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
        Optional<WorkflowInstance> existing = workflowRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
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

    @Transactional(readOnly = true)
    public List<WorkflowResponse> list() {
        return workflowRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(workflow -> response(workflow))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<WorkflowEventResponse> events(UUID id) {
        if (!workflowRepository.existsById(id)) {
            throw new EntityNotFoundException("Workflow not found: " + id);
        }
        return outboxRepository.findByWorkflowIdOrderByCreatedAtAsc(id).stream()
                .map(WorkflowEventResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public DashboardResponse dashboard() {
        List<WorkflowInstance> workflows = workflowRepository.findAllByOrderByCreatedAtDesc();
        Map<WorkflowState, Long> counts = workflows.stream()
                .collect(java.util.stream.Collectors.groupingBy(workflow -> workflow.state, java.util.stream.Collectors.counting()));
        long publishedEvents = workflows.stream()
                .map(workflow -> outboxRepository.findByWorkflowIdOrderByCreatedAtAsc(workflow.id))
                .flatMap(List::stream)
                .filter(event -> event.publishedAt != null)
                .count();
        long pendingEvents = workflows.stream()
                .map(workflow -> outboxRepository.findByWorkflowIdOrderByCreatedAtAsc(workflow.id))
                .flatMap(List::stream)
                .filter(event -> event.publishedAt == null)
                .count();
        return new DashboardResponse(workflows.size(), counts, publishedEvents, pendingEvents);
    }

    @Transactional
    public Optional<Claim> claimNext() {
        Instant now = Instant.now();
        List<WorkflowInstance> candidates = workflowRepository.findClaimable(
                List.of(WorkflowState.QUEUED, WorkflowState.RETRY_WAIT),
                WorkflowState.COMPENSATING,
                WorkflowState.RUNNING,
                now,
                PageRequest.of(0, 1));
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        WorkflowInstance workflow = candidates.get(0);
        if (workflow.state != WorkflowState.COMPENSATING) {
            workflow.state = WorkflowState.RUNNING;
        }
        workflow.leaseToken = UUID.randomUUID();
        workflow.leaseUntil = now.plusSeconds(30);
        return Optional.of(new Claim(workflow.id, workflow.leaseToken));
    }

    @Transactional
    public void executeClaim(Claim claim) {
        WorkflowInstance workflow = workflowRepository.findById(claim.workflowId())
                .orElseThrow(() -> new EntityNotFoundException("Workflow not found: " + claim.workflowId()));
        if (!claim.leaseToken().equals(workflow.leaseToken)) {
            return;
        }
        if (workflow.state == WorkflowState.COMPENSATING) {
            executeCompensation(workflow);
        } else if (workflow.state == WorkflowState.RUNNING) {
            executeStep(workflow);
        }
    }

    private void executeStep(WorkflowInstance workflow) {
        List<StepSpec> steps = readJson(workflow.definitionJson, STEPS_TYPE);
        List<CompletedStep> completed = readJson(workflow.completedStepsJson, COMPLETED_TYPE);
        Map<String, Object> context = readJson(workflow.contextJson, CONTEXT_TYPE);
        StepSpec step = steps.get(workflow.currentStep);
        try {
            Map<String, Object> result = handlerRegistry.require(step.type()).execute(
                    step.input(), context, workflow.id + ":" + step.name());
            completed.add(new CompletedStep(step, result));
            workflow.currentStep++;
            workflow.attempts = 0;
            workflow.contextJson = writeJson(context);
            workflow.completedStepsJson = writeJson(completed);
            clearLease(workflow);
            if (workflow.currentStep == steps.size()) {
                workflow.state = WorkflowState.SUCCEEDED;
                addEvent(workflow, "WORKFLOW_SUCCEEDED");
            } else {
                workflow.state = WorkflowState.QUEUED;
                addEvent(workflow, "STEP_SUCCEEDED");
            }
        } catch (Exception exception) {
            handleStepFailure(workflow, step, completed, exception);
        }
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

    private void executeCompensation(WorkflowInstance workflow) {
        List<CompletedStep> completed = readJson(workflow.completedStepsJson, COMPLETED_TYPE);
        Map<String, Object> context = readJson(workflow.contextJson, CONTEXT_TYPE);
        if (workflow.compensationIndex < 0) {
            finishCompensation(workflow);
            return;
        }
        CompletedStep completedStep = completed.get(workflow.compensationIndex);
        try {
            if (completedStep.step().compensation() != null) {
                var compensation = completedStep.step().compensation();
                handlerRegistry.require(compensation.type()).execute(
                        compensation.input(), context, workflow.id + ":" + completedStep.step().name() + ":compensate");
            }
        } catch (Exception exception) {
            workflow.compensationFailed = true;
            workflow.lastError = errorMessage(exception);
        }
        workflow.contextJson = writeJson(context);
        workflow.compensationIndex--;
        clearLease(workflow);
        if (workflow.compensationIndex < 0) {
            finishCompensation(workflow);
        } else {
            addEvent(workflow, "COMPENSATION_STEP_FINISHED");
        }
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

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Could not serialize workflow state", exception);
        }
    }

    private <T> T readJson(String value, TypeReference<T> type) {
        try {
            return objectMapper.readValue(value, type);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Could not read persisted workflow state", exception);
        }
    }

    public record Claim(UUID workflowId, UUID leaseToken) { }
}