package dev.durableflow.repository;

import dev.durableflow.domain.WorkflowEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<WorkflowEvent, UUID> {
    List<WorkflowEvent> findTop100ByPublishedAtIsNullOrderByCreatedAtAsc();

    @Transactional
    @Modifying
    @Query("update WorkflowEvent event set event.publishedAt = :publishedAt where event.id = :id and event.publishedAt is null")
    int markPublished(@Param("id") UUID id, @Param("publishedAt") Instant publishedAt);

    List<WorkflowEvent> findByWorkflowIdOrderByCreatedAtAsc(UUID workflowId);
}