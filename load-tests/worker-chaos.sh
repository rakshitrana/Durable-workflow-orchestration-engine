#!/usr/bin/env bash
set -euo pipefail

BASE_URL=${BASE_URL:-http://localhost:8080}
KEY="chaos-$(date +%s)-$$"

response=$(curl --fail --silent --show-error -X POST "$BASE_URL/api/workflows" \
  -H 'Content-Type: application/json' \
  -H "Idempotency-Key: $KEY" \
  -d '{"name":"worker-chaos","context":{},"steps":[{"name":"chaos-step","type":"set_value","input":{"key":"chaos","value":true}}]}')

workflow_id=$(printf '%s' "$response" | python3 -c 'import json,sys; print(json.load(sys.stdin)["id"])')
echo "workflow_id=$workflow_id"

# Run this from a terminal with the Java process in the foreground; otherwise
# stop and restart the application using your process manager before polling.
echo "Stop the application for 5 seconds, restart it, then run:"
echo "curl -fsS $BASE_URL/api/workflows/$workflow_id"
