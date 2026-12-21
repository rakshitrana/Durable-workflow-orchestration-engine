package dev.durableflow.repository;

import dev.durableflow.domain.WorkflowInstance;
import dev.durableflow.domain.WorkflowState;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkflowRepository extends JpaRepository<WorkflowInstance, UUID> {
    Optional<WorkflowInstance> findByIdempotencyKey(String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select workflow from WorkflowInstance workflow
            where (
                (workflow.state in :readyStates and (workflow.nextAttemptAt is null or workflow.nextAttemptAt <= :now))
                or (workflow.state = :compensatingState and (workflow.leaseUntil is null or workflow.leaseUntil <= :now))
                or (workflow.state = :runningState and workflow.leaseUntil <= :now)
            )
            order by workflow.createdAt asc
            """)
    List<WorkflowInstance> findClaimable(
            @Param("readyStates") List<WorkflowState> readyStates,
            @Param("compensatingState") WorkflowState compensatingState,
            @Param("runningState") WorkflowState runningState,
            @Param("now") Instant now,
            Pageable pageable);

    List<WorkflowInstance> findAllByOrderByCreatedAtDesc();
}