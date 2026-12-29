package dev.durableflow.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workflow_instances")
public class WorkflowInstance {
    @Id
    public UUID id;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 200)
    public String idempotencyKey;

    @Column(nullable = false, length = 100)
    public String name;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "definition", nullable = false, columnDefinition = "jsonb")
    public JsonNode definitionJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "context", nullable = false, columnDefinition = "jsonb")
    public JsonNode contextJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "completed_steps", nullable = false, columnDefinition = "jsonb")
    public JsonNode completedStepsJson;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    public WorkflowState state;

    @Column(name = "current_step", nullable = false)
    public int currentStep;

    @Column(nullable = false)
    public int attempts;

    @Column(name = "compensation_index", nullable = false)
    public int compensationIndex;

    @Column(name = "compensation_failed", nullable = false)
    public boolean compensationFailed;

    @Column(name = "last_error", length = 2000)
    public String lastError;

    @Column(name = "next_attempt_at")
    public Instant nextAttemptAt;

    @Column(name = "lease_until")
    public Instant leaseUntil;

    @Column(name = "lease_token")
    public UUID leaseToken;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;

    @Version
    public long version;

    @Column(name = "request_hash", nullable = false, length = 64)
    public String requestHash;

    @Column(name = "lease_version", nullable = false)
    public long leaseVersion;

    @Column(name = "compensation_attempts", nullable = false)
    public int compensationAttempts;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }
}