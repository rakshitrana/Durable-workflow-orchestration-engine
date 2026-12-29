# Benchmark and Chaos Testing

## Load test

The k6 staged load profile creates workflows through `POST /api/workflows`.

Run:

```bash
./load-tests/run-benchmark.sh
```

## Local result: 2026-12-29

Environment:

- Host: macOS 24.2.0, Apple Silicon, local Docker runtime
- Java: OpenJDK 21.0.12.1
- Docker: 29.10.1
- k6: 2.4.0
- Infrastructure: one local Spring process, PostgreSQL, Redis, and Kafka from Docker Compose
- Topology: one application process; no AWS deployment
- Profile: ramp from 5 arrivals/s to 50 arrivals/s over 4 minutes 30 seconds

Results:

- Completed workflow creations: 7,529
- Accepted workflows: 7,529
- HTTP failure rate: 0.00%
- Successful HTTP requests: 100.00%
- Measured HTTP throughput: 27.89 requests/sec
- Average HTTP latency: 14.91 ms
- Median HTTP latency: 5.60 ms
- p95 HTTP latency: 15.28 ms
- p99 HTTP latency: 147.71 ms
- Maximum HTTP latency: 1.738 seconds
- Dropped k6 iterations: 45
- Application health before run: UP
- Application health after run: UP

Thresholds:

- p95 below 500 ms: passed
- p99 below 1,000 ms: passed
- HTTP failure rate below 1%: passed

This is a one-run local development measurement. It is not an AWS benchmark, a multi-node benchmark, a sustained peak-capacity test, or proof of broker/worker chaos recovery.

## Smoke test

Run:

```bash
k6 run load-tests/workflow-smoke.js
```

The smoke run on the same environment completed 695 workflow creations with 100% successful checks and zero HTTP failures.

## Chaos testing status

The following have not yet been executed and must not be claimed on a CV:

- Killing and restarting the application during an in-flight workflow.
- PostgreSQL outage recovery.
- Kafka outage and outbox replay.
- Redis outage recovery.
- Concurrent idempotency-key stress.
- Multi-node worker lease recovery.
- AWS ECS/RDS/MSK/ElastiCache deployment and disaster testing.

Use `load-tests/worker-chaos.sh` to prepare a workflow and print the workflow ID/recovery command. The script does not automatically stop or kill the application because an interrupted process requires an explicit process-manager or terminal action.

## Safe interview wording

> Tested workflow creation with k6 against a Docker Compose deployment, completed 7,529 accepted requests with zero HTTP failures, and observed p95/p99 HTTP latency of 15.28 ms/147.71 ms in a local single-node run.

Do not use throughput or latency numbers from this machine for an AWS, multi-node, or production claim.
