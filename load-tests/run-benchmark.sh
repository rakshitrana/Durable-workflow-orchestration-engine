#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=$(cd "$(dirname "$0")/.." && pwd)
RUN_DIR="$ROOT_DIR/load-tests/results/$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$RUN_DIR"

{
  echo "date_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "hostname=$(hostname)"
  echo "os=$(uname -srm)"
  echo "java=$(java -version 2>&1 | head -1)"
  echo "docker=$(docker --version 2>/dev/null || true)"
  echo "k6=$(k6 version)"
} > "$RUN_DIR/environment.txt"

docker stats --no-stream > "$RUN_DIR/docker-stats-before.txt" 2>/dev/null || true

curl --fail --silent --show-error "${BASE_URL:-http://localhost:8080}/actuator/health/readiness" > "$RUN_DIR/health-before.json"

k6 run --summary-export "$RUN_DIR/k6-summary.json" \
  --out "json=$RUN_DIR/k6-metrics.json" \
  "$ROOT_DIR/load-tests/workflow-load.js"

curl --fail --silent --show-error "${BASE_URL:-http://localhost:8080}/actuator/health/readiness" > "$RUN_DIR/health-after.json"
docker stats --no-stream > "$RUN_DIR/docker-stats-after.txt" 2>/dev/null || true

echo "$RUN_DIR"
