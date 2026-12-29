package dev.durableflow.repository;

import dev.durableflow.domain.WorkflowEvent;
import dev.durableflow.domain.WorkflowInstance;
import dev.durableflow.domain.WorkflowState;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.node.JsonNodeFactory;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
class WorkflowPersistenceIntegrationTest {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Autowired
    private WorkflowRepository workflowRepository;

    @Autowired
    private OutboxRepository outboxRepository;

    @Autowired
    private EntityManager entityManager;

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void databaseRejectsDuplicateIdempotencyKeys() {
        WorkflowInstance original = workflow("same-key", WorkflowState.QUEUED, Instant.now());
        workflowRepository.saveAndFlush(original);

        WorkflowInstance duplicate = workflow("same-key", WorkflowState.QUEUED, Instant.now());
        assertThrows(DataIntegrityViolationException.class, () -> workflowRepository.saveAndFlush(duplicate));
    }

    @Test
    void claimQueryReturnsQueuedAndExpiredLeasesOnly() {
        Instant now = Instant.now();
        WorkflowInstance queued = workflow("queued", WorkflowState.QUEUED, now.minusSeconds(3));
        WorkflowInstance expired = workflow("expired", WorkflowState.RUNNING, now.minusSeconds(2));
        expired.leaseUntil = now.minusSeconds(1);
        WorkflowInstance leased = workflow("leased", WorkflowState.RUNNING, now.minusSeconds(1));
        leased.leaseUntil = now.plusSeconds(30);
        WorkflowInstance retryLater = workflow("retry-later", WorkflowState.RETRY_WAIT, now);
        retryLater.nextAttemptAt = now.plusSeconds(60);
        workflowRepository.saveAllAndFlush(List.of(queued, expired, leased, retryLater));

        Set<UUID> claimableIds = workflowRepository.findClaimable(
                        List.of(WorkflowState.QUEUED, WorkflowState.RETRY_WAIT),
                        WorkflowState.COMPENSATING,
                        WorkflowState.RUNNING,
                        now,
                        PageRequest.of(0, 10))
                .stream()
                .map(workflow -> workflow.id)
                .collect(Collectors.toSet());

        assertEquals(Set.of(queued.id, expired.id), claimableIds);
    }

    @Test
    void outboxEventCanBeMarkedPublishedOnce() {
        WorkflowInstance workflow = workflow("outbox-workflow", WorkflowState.QUEUED, Instant.now());
        workflowRepository.saveAndFlush(workflow);

        WorkflowEvent event = new WorkflowEvent();
        event.id = UUID.randomUUID();
        event.workflowId = workflow.id;
        event.eventType = "WORKFLOW_ACCEPTED";
        event.payload = JsonNodeFactory.instance.objectNode()
                .put("eventId", event.id.toString());
        event.createdAt = Instant.now();
        outboxRepository.saveAndFlush(event);

        Instant publishedAt = Instant.now();
        assertEquals(1, outboxRepository.markPublished(event.id, publishedAt));
        assertEquals(0, outboxRepository.markPublished(event.id, publishedAt.plusSeconds(1)));

        entityManager.clear();
        assertTrue(outboxRepository.findById(event.id).orElseThrow().publishedAt.equals(publishedAt));
    }

    @Test
    void queuedWorkflowHasNoLeaseAndCanBeClaimedAndCompleted() {
        Instant now = Instant.now();
        WorkflowInstance workflow = workflow("completion-test", WorkflowState.QUEUED, now);
        workflow.requestHash = "completion-test-hash";
        workflow.leaseToken = null;
        workflow.leaseUntil = null;
        workflowRepository.saveAndFlush(workflow);

        entityManager.clear();
        WorkflowInstance created = workflowRepository.findById(workflow.id).orElseThrow();
        assertTrue(created.leaseToken == null);
        assertTrue(created.leaseUntil == null);

        UUID leaseToken = UUID.randomUUID();
        Instant leaseUntil = now.plusSeconds(30);
        assertEquals(1, workflowRepository.claimLeaseNative(workflow.id, leaseToken, leaseUntil, now));

        entityManager.clear();
        WorkflowInstance claimed = workflowRepository.findById(workflow.id).orElseThrow();
        assertEquals(leaseToken, claimed.leaseToken);
        assertEquals(WorkflowState.RUNNING, claimed.state);

        claimed.state = WorkflowState.SUCCEEDED;
        claimed.currentStep = 1;
        claimed.leaseToken = null;
        claimed.leaseUntil = null;
        workflowRepository.saveAndFlush(claimed);

        entityManager.clear();
        assertEquals(WorkflowState.SUCCEEDED,
                workflowRepository.findById(workflow.id).orElseThrow().state);
    }

    private WorkflowInstance workflow(String idempotencyKey, WorkflowState state, Instant createdAt) {
        WorkflowInstance workflow = new WorkflowInstance();
        workflow.id = UUID.randomUUID();
        workflow.idempotencyKey = idempotencyKey;
        workflow.name = "integration-test";
        workflow.definitionJson = JsonNodeFactory.instance.arrayNode();
        workflow.contextJson = JsonNodeFactory.instance.objectNode();
        workflow.completedStepsJson = JsonNodeFactory.instance.arrayNode();
        workflow.state = state;
        workflow.currentStep = 0;
        workflow.attempts = 0;
        workflow.compensationIndex = -1;
        workflow.compensationFailed = false;
        workflow.createdAt = createdAt;
        workflow.updatedAt = createdAt;
        return workflow;
    }
}