package dev.durableflow.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class WorkflowWorker {
    private static final Logger logger = LoggerFactory.getLogger(WorkflowWorker.class);

    private final WorkflowService workflowService;

    public WorkflowWorker(WorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @Scheduled(fixedDelayString = "${engine.poll-delay-ms:500}")
    public void poll() {
        workflowService.claimNext().ifPresent(claim -> {
            try {
                workflowService.executeClaim(claim);
            } catch (RuntimeException exception) {
                logger.error("Workflow execution failed for {}", claim.workflowId(), exception);
            }
        });
    }
}