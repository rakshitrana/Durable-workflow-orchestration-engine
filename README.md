# Durable Workflow Orchestration Engine

A Java 21 and Spring Boot reference engine for durable, sequential workflows. PostgreSQL is the source of truth for workflow definitions, progress, retry schedules, worker leases, and the transactional outbox. Kafka carries lifecycle events; Redis records worker heartbeats. A PostgreSQL lease lets another worker reclaim an in-flight workflow after a process crash. Step handlers receive a stable workflow/step idempotency key and must use it with downstream systems to make retried side effects safe.

## Local development

Requirements: Java 21 and Docker Compose v2.

```sh
docker compose up -d
./gradlew bootRun
```

The API listens on `http://localhost:8080`. PostgreSQL migrations run at startup. Health is exposed at `/actuator/health` and `/actuator/health/readiness`.

Create a workflow:

```sh
curl -i http://localhost:8080/api/workflows \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-order-001' \
  -d '{
    "name": "demo-order",
    "context": {},
    "steps": [
      {"name": "reserve", "type": "set_value", "input": {"key": "reserved", "value": true}},
      {"name": "charge", "type": "set_value", "input": {"key": "charged", "value": true}}
    ]
  }'
```

The response includes the workflow UUID. Poll `GET /api/workflows/{workflowId}` to observe its durable state. Repeating the create request with the same idempotency key returns the existing instance. The built-in `set_value` handler is a demonstration; register application-specific `StepHandler` implementations for real work. A handler with external side effects must send the provided idempotency key to its downstream service. Compensation handlers should themselves be idempotent.

## Semantics and limitations

- Workflow progress and outbox insertion commit together in PostgreSQL. Kafka outages leave events pending for retry.
- Workflow execution is at-least-once across worker crashes. A crash after a downstream side effect but before its result is persisted can invoke the handler again; exactly-once behavior requires idempotent downstream operations or a shared transactional boundary.
- Retries use capped exponential backoff; exhausted workflows compensate completed steps in reverse order. A compensation error is recorded and ends in `COMPENSATION_FAILED`.
- Workers lease each workflow for 30 seconds. The current starter executes one step synchronously and does not heartbeat or renew a lease during a long-running handler; keep handlers short or extend this design before running long tasks.
- Kafka lifecycle events are at-least-once. Consumers should deduplicate using `eventId`.
- Redis is used for worker heartbeat/visibility, not correctness or locking. PostgreSQL row locks and leases coordinate workers.
- The example Compose Kafka cluster is single-node and only suitable for local development.

## Tests and build

```sh
./gradlew test
./gradlew bootJar
docker compose up -d
docker build -t durable-workflow-engine:local .
```

Unit tests cover retry scheduling and the sample handler. Expand coverage with PostgreSQL/Testcontainers tests for idempotent creation, concurrent claims, recovery after lease expiry, outbox restart behavior, and compensation failure before making reliability claims.

## AWS

See [deploy/aws/README.md](deploy/aws/README.md) for the ECS, RDS, MSK, ElastiCache, and CloudWatch deployment plan and production checklist. No cloud resources or benchmark/coverage claims are provisioned by this repository.

## CV wording

Use only measurements you have actually collected. A defensible draft after the corresponding work is complete:

> Built a Java 21/Spring Boot durable workflow engine with PostgreSQL-backed progress, idempotency keys, capped retries, reverse-order saga compensation, and a transactional outbox to Kafka; used lease-based recovery to reclaim work after worker crashes.

Add throughput, p99 latency, node count, chaos-test results, AWS deployment details, and coverage only after you run and publish repeatable measurements. This starter is not yet a benchmarked, chaos-tested, or production AWS deployment.

## Console and API documentation

Once the application is running, open:

- `http://localhost:8080/` for the workflow dashboard
- `http://localhost:8080/swagger-ui.html` for interactive Swagger API documentation
- `http://localhost:8080/v3/api-docs` for the OpenAPI JSON document

The dashboard automatically refreshes workflow and outbox state every three seconds.
