# Durable Workflow Orchestration Engine — Project Documentation

## 1. Executive summary

This project is a Java 21 and Spring Boot durable workflow orchestration engine. It accepts ordered workflow definitions, stores execution state in PostgreSQL, executes steps through durable worker leases, retries transient failures with capped exponential backoff, compensates completed steps after terminal failure, and publishes lifecycle events to Kafka using the transactional outbox pattern.

Redis stores short-lived worker heartbeat information. Redis does not decide workflow correctness. PostgreSQL is the source of truth, and Kafka delivery is at-least-once.

## 2. Problem statement

A distributed workflow can span inventory, payment, shipment, notification, or other external operations. An ordinary HTTP request can fail after only part of the workflow has run. A distributed system must answer:

- Which step succeeded?
- Which step is currently running?
- How should transient failures retry?
- How should completed operations be reversed?
- How can another worker resume after a process crash?
- How can workflow state change and event publication remain consistent?
- How can repeated requests avoid duplicating work?

The engine provides durable state and recovery boundaries for these concerns.

## 3. Technology stack

| Area | Technology |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 4.2 |
| API | Spring MVC, Jakarta validation |
| Persistence | PostgreSQL, Spring Data JPA |
| Migration | Flyway |
| Event broker | Kafka |
| Worker visibility | Redis |
| API documentation | SpringDoc/OpenAPI |
| Dashboard | HTML, CSS, JavaScript |
| Local infrastructure | Docker Compose |
| Testing | JUnit 5, Testcontainers |
| Coverage | JaCoCo |
| Load testing | k6 |
| CI | GitHub Actions |
| Target deployment | ECS/EKS, RDS, MSK, ElastiCache, CloudWatch |

## 4. Project goals

### Implemented

- Durable workflow persistence
- Idempotent workflow creation
- PostgreSQL worker claims and leases
- Sequential step execution
- Step result persistence
- Capped exponential retry backoff
- Reverse-order saga compensation
- Transactional outbox event records
- Kafka lifecycle publishing
- Redis worker heartbeats
- REST API
- Browser dashboard
- Swagger/OpenAPI documentation
- Docker Compose development infrastructure
- GitHub Actions build and test workflow
- k6 smoke and staged load tests

### Not yet verified or completed

- Real payment, inventory, shipment, and notification handlers
- Worker crash and broker/worker chaos-run evidence
- Lease renewal during long-running handlers
- AWS infrastructure provisioning
- AWS load testing and multi-node benchmarking
- Production monitoring dashboards and alerts
- Exactly-once external side effects

## 5. System architecture

```mermaid
flowchart LR
    Browser["Browser dashboard / REST client"]
    API["Spring Boot REST API"]
    Worker["Workflow worker"]
    Outbox["Outbox publisher"]
    DB[("PostgreSQL\nsource of truth")]
    Redis[("Redis\nworker heartbeats")]
    Kafka["Kafka"]
    Consumers["Lifecycle event consumers"]

    Browser --> API
    API -->|Validate and persist workflow| DB
    Worker -->|Poll and claim workflows| DB
    Worker -->|Persist step result, retry, or compensation| DB
    Worker -->|Heartbeat| Redis
    Outbox -->|Read unpublished events| DB
    Outbox -->|Publish lifecycle event| Kafka
    Kafka --> Consumers
```

The application is self-contained in one local Spring Boot process. REST handling, workflow polling, outbox publishing, Redis heartbeat refresh, and static dashboard content run in that process.

## 6. Service responsibilities

### 6.1 REST API

Responsibilities:

- Validate workflow requests
- Require and validate idempotency keys
- Validate handler types
- Create or find workflows
- Return workflow status
- List workflows, events, and dashboard metrics
- Expose readiness and Actuator health

Primary endpoints:

| Method | Endpoint | Purpose |
|---|---|---|
| POST | `/api/workflows` | Create workflow |
| GET | `/api/workflows` | List workflows |
| GET | `/api/workflows/{id}` | Get workflow status |
| GET | `/api/workflows/{id}/events` | Get lifecycle events |
| GET | `/api/dashboard` | Dashboard summary |
| GET | `/actuator/health/readiness` | Readiness probe |
| GET | `/swagger-ui.html` | Swagger UI |
| GET | `/` | Browser dashboard |

### 6.2 Workflow worker

Responsibilities:

- Poll PostgreSQL for claimable workflows
- Acquire a lease
- Execute the current step
- Persist progress and advance the step index
- Schedule retries
- Begin compensation after retry exhaustion
- Execute compensation steps in reverse order
- Validate stale leases before committing

### 6.3 Step-handler registry

Step handlers are registered by their string `type` value. The current implementation provides demonstration handlers.

Each handler can receive:

- Step input
- Workflow context
- Stable workflow/step idempotency key

A real production handler must use the idempotency key with a downstream system. Examples include inventory reservation, payment capture, shipment creation, or notification delivery.

### 6.4 Retry policy

The retry delay is capped exponential backoff:

```text
attempt delay = min(initialBackoff × 2^(attempts - 1), 5 minutes)
```

Example with a 500 ms initial delay:

| Attempt state | Delay |
|---|---|
| First failure | 500 ms |
| Second failure | 1 second |
| Third failure | 2 seconds |
| Large or later attempts | Capped at 5 minutes |

A step exhausts retries when its attempts reach `maxAttempts`.

### 6.5 Outbox publisher

Responsibilities:

- Read unpublished outbox events
- Publish events to Kafka
- Mark events published only after Kafka acknowledgement
- Retry events indefinitely until successful publication

Kafka delivery is at-least-once.

### 6.6 Redis heartbeat

Responsibilities:

- Write a short-lived worker heartbeat key
- Refresh the key periodically
- Permit operational visibility of active workers

Redis is not a source of truth and is not used to arbitrate workflow leases.

## 7. Data model

### Workflow instance

| Field | Purpose |
|---|---|
| `id` | Workflow UUID |
| `idempotency_key` | Prevent duplicate workflow creation |
| `name` | Workflow name |
| `definition` | Ordered workflow step definitions |
| `context` | Durable mutable workflow context |
| `completed_steps` | Durable output from completed steps |
| `state` | Current workflow state |
| `current_step` | Current step index |
| `attempts` | Attempts for the current step |
| `compensation_index` | Reverse compensation position |
| `compensation_failed` | Whether compensation failed |
| `last_error` | Most recent error |
| `next_attempt_at` | Retry execution time |
| `lease_until` | Worker lease expiry |
| `lease_token` | Worker claim token |
| `created_at` | Creation time |
| `updated_at` | Last update time |
| `version` | JPA optimistic version |

### Outbox event

| Field | Purpose |
|---|---|
| `id` | Event UUID |
| `workflow_id` | Workflow reference |
| `event_type` | Lifecycle event name |
| `payload` | JSON event payload |
| `created_at` | Event creation time |
| `published_at` | Kafka acknowledgement time |

## 8. Workflow states

```mermaid
stateDiagram-v2
    [*] --> QUEUED
    QUEUED --> RUNNING
    RUNNING --> SUCCEEDED
    RUNNING --> RETRY_WAIT
    RETRY_WAIT --> RUNNING
    RUNNING --> COMPENSATING
    RETRY_WAIT --> COMPENSATING
    COMPENSATING --> FAILED
    COMPENSATING --> COMPENSATION_FAILED
    SUCCEEDED --> [*]
    FAILED --> [*]
    COMPENSATION_FAILED --> [*]
```

| State | Meaning |
|---|---|
| `QUEUED` | Waiting for a worker |
| `RUNNING` | A worker holds the lease |
| `RETRY_WAIT` | A step failed and is waiting for retry |
| `COMPENSATING` | Completed steps are being reversed |
| `SUCCEEDED` | All steps completed |
| `FAILED` | Forward execution or compensation ended normally |
| `COMPENSATION_FAILED` | Compensation encountered an error |

## 9. Workflow creation flow

```mermaid
sequenceDiagram
    actor Client
    participant API as REST API
    participant DB as PostgreSQL
    participant Worker

    Client->>API: POST /api/workflows<br/>Idempotency-Key
    API->>API: Validate request
    API->>DB: Find idempotency key
    alt Existing key
        DB-->>API: Existing workflow
        API-->>Client: Existing workflow
    else New key
        API->>DB: Insert workflow in QUEUED state
        API->>DB: Insert WORKFLOW_ACCEPTED outbox event
        DB-->>API: Transaction committed
        API-->>Client: 202 Accepted + workflow ID
    end
```

An idempotency key prevents duplicate workflow creation for repeated or concurrent requests.

## 10. Workflow execution flow

```mermaid
sequenceDiagram
    participant Worker
    participant DB as PostgreSQL
    participant Handler as Step handler

    loop Poll for work
        Worker->>DB: Find claimable workflow
        DB-->>Worker: Workflow row
        Worker->>DB: Set RUNNING and create lease
        Worker->>Handler: Execute current step
        alt Step succeeds
            Handler-->>Worker: Durable result
            Worker->>DB: Save result and advance step
        else Step fails
            Worker->>DB: Increment attempts
            alt Retry remains
                Worker->>DB: Set RETRY_WAIT and next attempt time
            else Retries exhausted
                Worker->>DB: Set COMPENSATING
            end
        end
    end
```

Forward execution is sequential. Each successful step result is committed before the workflow advances.

## 11. Worker crash recovery

```mermaid
sequenceDiagram
    participant W1 as Worker A
    participant W2 as Worker B
    participant DB as PostgreSQL

    W1->>DB: Claim workflow and set lease
    W1->>W1: Execute step
    Note over W1: Process crashes
    W2->>DB: Find expired lease
    W2->>DB: Reclaim workflow
    W2->>W2: Execute or resume workflow
```

A crash leaves the workflow state in PostgreSQL. The lease expires and another worker can reclaim it.

The engine executes handlers at-least-once. A crash after an external side effect and before state persistence can cause handler replay. Exactly-once external behavior requires downstream idempotency or a shared transaction.

## 12. Saga compensation flow

```mermaid
sequenceDiagram
    participant Worker
    participant DB as PostgreSQL
    participant Compensation as Compensation handler

    Worker->>DB: Retry limit reached
    Worker->>DB: Set COMPENSATING
    loop Completed steps, reverse order
        Worker->>DB: Read completed step
        Worker->>Compensation: Run compensation
        alt Compensation succeeds
            Worker->>DB: Move to previous step
        else Compensation fails
            Worker->>DB: Record compensation failure
        end
    end
    Worker->>DB: Set FAILED or COMPENSATION_FAILED
```

Example:

1. Inventory reservation succeeds.
2. Payment fails terminally.
3. Inventory reservation compensation executes.
4. Workflow becomes `FAILED`.

If compensation fails, the workflow becomes `COMPENSATION_FAILED` and requires operational inspection or replay.

## 13. Transactional outbox flow

```mermaid
sequenceDiagram
    participant Workflow
    participant DB as PostgreSQL
    participant Publisher
    participant Kafka

    Workflow->>DB: Commit workflow state
    Workflow->>DB: Commit outbox event
    loop Poll pending events
        Publisher->>DB: Read unpublished events
        Publisher->>Kafka: Publish event
        Kafka-->>Publisher: Acknowledgement
        Publisher->>DB: Set published_at
    end
```

The workflow state and outbox event commit together. Kafka interruption does not lose lifecycle events already written to PostgreSQL.

Consumers must deduplicate Kafka messages using `eventId`.

## 14. Local infrastructure

```mermaid
flowchart LR
    App["Spring Boot application<br/>port 8080"]
    PG[("PostgreSQL 17<br/>port 5432")]
    Redis[("Redis 7<br/>port 6379")]
    Kafka["Apache Kafka 4<br/>port 9092"]

    App <--> PG
    App <--> Redis
    App --> Kafka
```

Start the infrastructure and application:

```bash
docker compose up -d
./gradlew bootRun
```

Useful URLs:

```text
Dashboard:  http://localhost:8080/
Swagger:    http://localhost:8080/swagger-ui.html
Readiness:  http://localhost:8080/actuator/health/readiness
```

## 15. AWS target architecture

```mermaid
flowchart LR
    User["Users"]
    DNS["Route 53"]
    ALB["Application Load Balancer"]
    ECS["ECS Fargate / EKS"]
    RDS[("RDS PostgreSQL")]
    ElastiCache[("ElastiCache Redis")]
    MSK["Amazon MSK"]
    Secrets["Secrets Manager"]
    CW["CloudWatch"]
    ECR["Amazon ECR"]

    User --> DNS --> ALB --> ECS
    ECS <--> RDS
    ECS <--> ElastiCache
    ECS --> MSK
    ECS --> Secrets
    ECS --> CW
    ECR --> ECS
```

| Responsibility | AWS service |
|---|---|
| Container compute | ECS Fargate or EKS |
| Workflow database | RDS PostgreSQL Multi-AZ |
| Kafka | Amazon MSK |
| Worker heartbeats | ElastiCache Redis |
| Secrets | Secrets Manager |
| Logs and metrics | CloudWatch |
| Load balancing | Application Load Balancer |
| DNS | Route 53 |
| Container image | Amazon ECR |
| CI/CD | GitHub Actions with OIDC |

No AWS resources are currently provisioned. A deployed AWS architecture should require separate implementation and validation.

## 16. Scalability

Horizontal scaling requires:

- Stateless API instances
- PostgreSQL lease coordination
- Database connection pool tuning
- Partition-aware Kafka event publishing
- Lease renewal for long handlers
- Outbox dispatcher scaling
- Consumer idempotency
- Metrics for outbox backlog and worker lease age
- Database indexes for claimable workflows
- Operational alerts for failed workflows

PostgreSQL remains the concurrency and recovery authority. Redis should not become the workflow state store.

## 17. Observability

### Recommended metrics

- Workflow creation rate
- Active workflow count
- Step success and failure rate
- Retry count
- Compensation count
- Compensation failure count
- Outbox backlog
- Oldest unpublished event age
- Kafka publish failures
- Worker heartbeat count
- Worker lease reclamation count
- Step latency
- HTTP p50/p95/p99 latency
- PostgreSQL connection pool usage
- PostgreSQL query latency

### Recommended alarms

- Readiness probe failure
- Rising outbox backlog
- No worker heartbeats
- Repeated compensation failures
- PostgreSQL connection saturation
- Kafka publish failures
- Worker crash-looping
- Lease reclamation storm
- Retry or failure-rate spike

## 18. Test strategy

### Unit tests

- Retry backoff calculation
- Backoff cap
- Invalid backoff input
- Step context updates
- Invalid step input

### Persistence integration tests

- Duplicate idempotency keys
- Concurrent workflow creation
- Claimable workflow selection
- Expired lease reclamation
- Outbox mark-published behavior
- Compensation state persistence

### End-to-end tests

- Create workflow
- Execute successful steps
- Query successful state
- Retry a transient failure
- Retry until terminal failure
- Execute compensation
- Reconcile an outbox event
- Restart a worker during execution

### Chaos tests

- Kill a worker after step success
- Kill a worker before step state commit
- Stop Kafka
- Restart Kafka
- Stop Redis
- Stop PostgreSQL
- Restart PostgreSQL
- Duplicate a handler delivery
- Reclaim an expired lease concurrently

## 19. Load-testing status

A k6 smoke test and staged load test are included in `load-tests/`.

The first staged local run recorded:

- 7,529 completed workflow creation requests
- 27.89 requests/second
- 0% HTTP failures
- p95 HTTP latency: 15.28 ms
- p99 HTTP latency: 147.71 ms
- Application remained `UP` before and after the test

This result is from a one-process local Docker environment. It is not a multi-node, AWS, sustained peak, or chaos-tested result.

Run:

```bash
./load-tests/run-benchmark.sh
```

Raw run outputs are in `load-tests/results/` locally and excluded from Git.

## 20. Security considerations

Before public deployment:

- Require authentication and authorization
- Enforce TLS at the load balancer
- Store credentials in Secrets Manager
- Restrict PostgreSQL, Redis, and Kafka network access
- Limit workflow definition and context size
- Add rate limiting
- Add tenant isolation
- Restrict handler types
- Prevent unauthenticated webhook or event endpoints
- Encrypt Kafka and database traffic
- Audit workflow creation and compensation
- Avoid logging secrets or customer data
- Add request tracing and correlation IDs

## 21. Known limitations

- `set_value` is demonstration behavior rather than a real business transaction.
- The implementation does not renew leases during long-running handlers.
- External side-effect exactly-once behavior is not guaranteed.
- Kafka event delivery is at-least-once.
- Redis is visibility support, not a durability mechanism.
- Worker crash and broker chaos tests are not yet completed.
- AWS infrastructure is not currently deployed.
- Real compensation handlers require idempotency and business rollback rules.

## 22. Interview explanation

> “The client submits a workflow to a Spring Boot API. PostgreSQL stores the workflow definition, progress, retry schedule, worker lease, and outbox event. A worker claims the workflow using a durable lease and executes each step sequentially. It persists each result before advancing. A crash can be recovered by another worker after lease expiry. Retries use capped exponential backoff, and terminal failures compensate completed steps in reverse order. Lifecycle events are committed to PostgreSQL and published to Kafka by a relaunchable outbox publisher. Redis provides worker visibility, but PostgreSQL remains the source of truth.”

## 23. CV wording

Verified local wording:

> Built a Java 21/Spring Boot durable workflow orchestration engine with PostgreSQL-backed state, idempotency keys, worker leases, capped retries, reverse-order saga compensation, Redis heartbeat visibility, and a transactional outbox for Kafka lifecycle events.

Load-testing wording:

> Ran a k6 staged load test against Docker Compose; validated 7,529 successful workflow creations with zero HTTP failures and measured p95/p99 HTTP latency of 15.28 ms/147.71 ms in a local single-node run.

AWS wording should be used only after actual deployment:

> Deployed on ECS/EKS, RDS PostgreSQL, Amazon MSK, ElastiCache, and CloudWatch with CI/CD.

## 24. Recommended roadmap

1. Add real order, inventory, payment, and shipment handlers.
2. Add downstream idempotency records for every external operation.
3. Implement lease renewal for long-running tasks.
4. Add dead-letter handling and compensation replay.
5. Add OpenTelemetry tracing and Prometheus metrics.
6. Complete worker crash and Kafka outage chaos tests.
7. Add Terraform or AWS CDK infrastructure.
8. Deploy an isolated AWS test environment.
9. Run repeated multi-node benchmark tests.
10. Add a short architecture and demo video to the GitHub repository.
