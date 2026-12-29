package dev.durableflow.repository;

import dev.durableflow.domain.WorkflowInstance;
import dev.durableflow.domain.WorkflowState;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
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

    @Query(value = """
            select * from workflow_instances
            where (
                (state in ('QUEUED', 'RETRY_WAIT') and (next_attempt_at is null or next_attempt_at <= :now))
                or (state = 'COMPENSATING' and (next_attempt_at is null or next_attempt_at <= :now) and (lease_until is null or lease_until <= :now))
                or (state = 'RUNNING' and lease_until <= :now)
            )
            order by created_at asc
            for update skip locked
            limit 1
            """, nativeQuery = true)
    List<WorkflowInstance> findClaimableNative(@Param("now") Instant now);

    @Modifying
    @Query(value = """
            update workflow_instances
            set state = case when state = 'COMPENSATING' then 'COMPENSATING' else 'RUNNING' end,
                lease_token = :leaseToken,
                lease_until = :leaseUntil,
                lease_version = lease_version + 1,
                version = version + 1,
                attempts = case
                    when state = 'RETRY_WAIT' then attempts
                    else attempts
                end,
                updated_at = :now
            where id = :workflowId
              and (lease_until is null or lease_until <= :now)
              and (
                    state in ('QUEUED', 'RETRY_WAIT')
                    or state = 'COMPENSATING'
                    or state = 'RUNNING'
              )
            """, nativeQuery = true)
    int claimLeaseNative(
            @Param("workflowId") UUID workflowId,
            @Param("leaseToken") UUID leaseToken,
            @Param("leaseUntil") Instant leaseUntil,
            @Param("now") Instant now);

    @Modifying
    @Query(value = """
            update workflow_instances
            set updated_at = :now
            where id = :workflowId
              and lease_token = :leaseToken
              and lease_version = :leaseVersion
            """, nativeQuery = true)
    int renewLeaseNative(
            @Param("workflowId") UUID workflowId,
            @Param("leaseToken") UUID leaseToken,
            @Param("leaseVersion") long leaseVersion,
            @Param("now") Instant now);
}