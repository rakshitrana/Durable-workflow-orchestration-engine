package dev.durableflow.service;

import dev.durableflow.domain.StepSpec;
import dev.durableflow.domain.WorkflowRequest;
import dev.durableflow.domain.WorkflowState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class WorkflowCompensationIntegrationTest {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private WorkflowService workflowService;

    @Autowired
    private WorkflowWorker workflowWorker;

    @Test
    void successfulInventoryCompensationClearsInventoryFlag() throws Exception {
        WorkflowRequest request = new WorkflowRequest(
                "inventory-then-fail",
                List.of(
                        new StepSpec(
                                "reserve",
                                "reserve_inventory",
                                Map.of("sku", "SKU-1", "quantity", 1),
                                1,
                                100L,
                                new dev.durableflow.domain.CompensationSpec(
                                        "release_inventory", Map.of())),
                        new StepSpec(
                                "fail",
                                "fail",
                                Map.of("message", "terminal failure"),
                                1,
                                100L,
                                null)),
                Map.of());

        WorkflowResponse created = workflowService.create("compensation-integration-" + Instant.now().toEpochMilli(), request);

        Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
        WorkflowResponse current;
        do {
            workflowWorker.poll();
            Thread.sleep(100);
            current = workflowService.get(created.id());
        } while (current.state() != WorkflowState.FAILED
                && current.state() != WorkflowState.COMPENSATION_FAILED
                && Instant.now().isBefore(deadline));

        assertEquals(WorkflowState.FAILED, current.state());
        assertFalse((Boolean) current.context().getOrDefault("inventoryReserved", true));
    }
}
