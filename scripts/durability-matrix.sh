#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

if [ -z "${JAVA_HOME:-}" ] && command -v /usr/libexec/java_home >/dev/null 2>&1; then
  JAVA_HOME="$(/usr/libexec/java_home)"
  export JAVA_HOME
fi

AGENT_PORT="${AGENT_PORT:-8081}"
DOWNSTREAM_PORT="${DOWNSTREAM_PORT:-8082}"
DATA_DIR="${DATA_DIR:-$ROOT/data/matrix}"
LOG_DIR="$ROOT/logs"
mkdir -p "$DATA_DIR" "$LOG_DIR"

if [ ! -f agent-service/target/agent-service-1.0.0.jar ]; then
  mvn -q -DskipTests package
fi

port_busy() {
  lsof -nP -iTCP:"$1" -sTCP:LISTEN >/dev/null 2>&1
}

wait_health() {
  local url="$1" name="$2" log="$3"
  for _ in $(seq 1 80); do
    if curl -sf "$url" >/dev/null 2>&1; then
      return 0
    fi
    sleep 0.25
  done
  echo "$name failed to start" >&2
  tail -20 "$log" >&2 || true
  return 1
}

wait_port_free() {
  local port="$1"
  for _ in $(seq 1 60); do
    port_busy "$port" || return 0
    sleep 0.2
  done
  return 1
}

count_refunds() {
  curl -s "http://localhost:$DOWNSTREAM_PORT/refunds" |
    python3 -c 'import json,sys; print(len(json.load(sys.stdin)))'
}

run_mode() {
  local mode="$1"
  local case_dir="$DATA_DIR/$mode"
  rm -rf "$case_dir"
  mkdir -p "$case_dir/agent" "$case_dir/downstream"

  DOWNSTREAM_DATA_DIR="$case_dir/downstream" SERVER_PORT="$DOWNSTREAM_PORT" \
    java -jar downstream-service/target/downstream-service-1.0.0.jar \
    > "$LOG_DIR/matrix-downstream-$mode.log" 2>&1 &
  local dpid=$!
  wait_health "http://localhost:$DOWNSTREAM_PORT/actuator/health" "downstream" "$LOG_DIR/matrix-downstream-$mode.log"

  AGENT_DATA_DIR="$case_dir/agent" SERVER_PORT="$AGENT_PORT" \
    DOWNSTREAM_URL="http://localhost:$DOWNSTREAM_PORT" \
    DEMO_CRASH_STEP=s2-refund DEMO_CRASH_MODE=AFTER_TOOL DEMO_HARD_CRASH=true \
    java -jar agent-service/target/agent-service-1.0.0.jar \
    > "$LOG_DIR/matrix-agent-$mode-1.log" 2>&1 &
  local apid=$!
  wait_health "http://localhost:$AGENT_PORT/actuator/health" "agent" "$LOG_DIR/matrix-agent-$mode-1.log"

  local response run_id
  response=$(curl -sS -m 5 -X POST "http://localhost:$AGENT_PORT/api/runs" \
    -H 'Content-Type: application/json' \
    -d "{\"orderId\":\"ORDER-1001\",\"user\":\"alice\",\"amountCents\":29900,\"reason\":\"用户申请退款\",\"durability\":\"$mode\"}" \
    2>/dev/null || true)
  run_id=$(printf '%s' "$response" | python3 -c 'import json,sys; print(json.load(sys.stdin)["runId"])' 2>/dev/null || true)
  if [ -z "$run_id" ]; then
    run_id=$(ls -1 "$case_dir/agent/runs" | tail -1)
  fi

  for _ in $(seq 1 60); do
    if ! kill -0 "$apid" 2>/dev/null; then break; fi
    sleep 0.2
  done
  local before
  before=$(count_refunds)

  wait_port_free "$AGENT_PORT" || true
  AGENT_DATA_DIR="$case_dir/agent" SERVER_PORT="$AGENT_PORT" \
    DOWNSTREAM_URL="http://localhost:$DOWNSTREAM_PORT" \
    java -jar agent-service/target/agent-service-1.0.0.jar \
    > "$LOG_DIR/matrix-agent-$mode-2.log" 2>&1 &
  local apid2=$!
  wait_health "http://localhost:$AGENT_PORT/actuator/health" "agent restart" "$LOG_DIR/matrix-agent-$mode-2.log"

  curl -s -o /dev/null -X POST "http://localhost:$AGENT_PORT/api/runs/$run_id/resume"

  local state="" after replayed
  for _ in $(seq 1 100); do
    state=$(curl -s "http://localhost:$AGENT_PORT/api/runs/$run_id" |
      python3 -c 'import json,sys; print(json.load(sys.stdin)["state"])')
    if [ "$state" = "COMPLETED" ]; then break; fi
    sleep 0.2
  done
  after=$(count_refunds)
  replayed=$(curl -s "http://localhost:$AGENT_PORT/api/runs/$run_id" |
    python3 -c 'import json,sys; v=json.load(sys.stdin); print(next((s["replayed"] for s in v["steps"] if s["stepId"]=="s2-refund"), False))')

  echo "$mode|$before|$after|$replayed|$state"

  kill "$apid2" "$dpid" 2>/dev/null || true
  wait_port_free "$AGENT_PORT" || true
  wait_port_free "$DOWNSTREAM_PORT" || true
}

echo "mode|refunds_after_crash|refunds_after_resume|replayed|final_state"
for mode in NAIVE JOURNAL_ONLY DURABLE; do
  run_mode "$mode"
done
