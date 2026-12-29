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
- Workflow execution is at-least-once across worker crashes. A crash after a downstream side effect but before its result is persisted can invoke the handler again; exactly-once external behavior requires downstream idempotency or a shared transactional boundary.
- Retries use capped exponential backoff. Exhausted workflows compensate completed steps in reverse order; compensation failures are retried before reaching `COMPENSATION_FAILED`.
- Workers lease each workflow for 30 seconds. Long-running handlers need lease renewal before production use.
- Kafka lifecycle events are at-least-once. Consumers should deduplicate using `eventId`.
- Redis is used for worker heartbeat/visibility, not correctness or locking. PostgreSQL leases coordinate workers.
- The fake payment, inventory, shipment, and notification handlers are demonstrations and do not yet persist external-operation status or unique idempotency records.
- Worker crash and broker chaos tests are not yet completed. The local Compose Kafka cluster is single-node and only suitable for development.

## Tests and build

```sh
./gradlew test
./gradlew bootJar
docker compose up -d
docker build -t durable-workflow-engine:local .
```

Unit tests cover retry scheduling and the sample handler. Expand coverage with PostgreSQL/Testcontainers tests for idempotent creation, concurrent claims, recovery after lease expiry, outbox restart behavior, and compensation failure before making reliability claims.

## Real order handlers

Version 1 includes fake in-process order handlers:

- `reserve_inventory` / `release_inventory`
- `charge_payment` / `refund_payment`
- `schedule_shipment` / `cancel_shipment`
- `send_notification`, treated as the final step

These handlers demonstrate a saga, but their external-operation idempotency and status records are still a roadmap item. They must not be described as real payment or inventory integrations.

## AWS

See [deploy/aws/README.md](deploy/aws/README.md) for the ECS, RDS, MSK, ElastiCache, and CloudWatch deployment plan and production checklist. No cloud resources or benchmark/coverage claims are provisioned by this repository.


Add throughput, p99 latency, node count, chaos-test results, AWS deployment details, and coverage only after you run and publish repeatable measurements. This starter is not yet a benchmarked, chaos-tested, or production AWS deployment.
