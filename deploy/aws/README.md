# AWS deployment starter

Run this service on ECS behind an Application Load Balancer, with RDS PostgreSQL as the system of record, Amazon MSK for workflow events, ElastiCache Redis for worker heartbeats, and CloudWatch for logs and metrics. The ECS task definition needs port 8080 and the health check `/actuator/health/readiness`. Supply database credentials through Secrets Manager and configure `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`, `KAFKA_BOOTSTRAP_SERVERS`, `REDIS_HOST`, and `WORKFLOW_EVENTS_TOPIC` for the environment.

Before production, use private subnets, TLS for RDS/MSK/Redis, IAM task roles, Secrets Manager, multi-AZ database with backups, replicated Kafka topics, ECS deployment circuit breakers, autoscaling, and alarms for task health, outbox age, workflow failures, and database saturation. Restrict the ALB to authenticated callers. Redis is not a source of workflow truth.

Run at least two ECS tasks to exercise concurrent worker leasing. Tune the database connection pool and poll interval with load tests before scaling. Kafka lifecycle events are at-least-once; consumers must deduplicate on `eventId`.

This is an operations guide, not deploy-ready Terraform. Add account-specific infrastructure-as-code, IAM/network policies, TLS configuration, and a reviewed rollout before deploying to AWS.
