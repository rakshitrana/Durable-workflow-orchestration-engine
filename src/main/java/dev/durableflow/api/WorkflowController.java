package dev.durableflow.api;

import dev.durableflow.domain.WorkflowRequest;
import dev.durableflow.service.DashboardResponse;
import dev.durableflow.service.WorkflowEventResponse;
import dev.durableflow.service.WorkflowResponse;
import dev.durableflow.service.WorkflowService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/workflows")
public class WorkflowController {
    private final WorkflowService workflowService;

    public WorkflowController(WorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public WorkflowResponse create(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody WorkflowRequest request) {
        return workflowService.create(idempotencyKey, request);
    }

    @GetMapping("/{workflowId}")
    public WorkflowResponse get(@PathVariable UUID workflowId) {
        return workflowService.get(workflowId);
    }

    @GetMapping
    public List<WorkflowResponse> list() {
        return workflowService.list();
    }

    @GetMapping("/{workflowId}/events")
    public List<WorkflowEventResponse> events(@PathVariable UUID workflowId) {
        return workflowService.events(workflowId);
    }

    @GetMapping("/dashboard")
    public DashboardResponse dashboard() {
        return workflowService.dashboard();
    }
}