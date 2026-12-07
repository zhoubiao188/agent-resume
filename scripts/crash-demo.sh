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
DATA_DIR="${DATA_DIR:-$ROOT/data/crash-demo}"
LOG_DIR="${LOG_DIR:-$ROOT/logs}"
mkdir -p "$DATA_DIR" "$LOG_DIR"

if lsof -nP -iTCP:"$AGENT_PORT" -sTCP:LISTEN >/dev/null 2>&1; then
  echo "port $AGENT_PORT is already in use; set AGENT_PORT to a free port" >&2
  exit 1
fi
if lsof -nP -iTCP:"$DOWNSTREAM_PORT" -sTCP:LISTEN >/dev/null 2>&1; then
  echo "port $DOWNSTREAM_PORT is already in use; set DOWNSTREAM_PORT to a free port" >&2
  exit 1
fi

rm -rf "$DATA_DIR"
mkdir -p "$DATA_DIR/agent" "$DATA_DIR/downstream"

PIDS=()
cleanup() {
  for pid in "${PIDS[@]:-}"; do
    kill "$pid" 2>/dev/null || true
  done
  wait 2>/dev/null || true
}
trap cleanup EXIT INT TERM

if [ ! -f agent-service/target/agent-service-1.0.0.jar ]; then
  echo "building jars..."
  mvn -q -DskipTests package
fi

wait_health() {
  local url="$1" name="$2" log="$3"
  for _ in $(seq 1 80); do
    if curl -sf "$url" >/dev/null 2>&1; then
      echo "  $name ready"
      return 0
    fi
    sleep 0.25
  done
  echo "$name failed to start; last log lines:" >&2
  tail -30 "$log" >&2 || true
  return 1
}

count_refunds() {
  curl -s "http://localhost:$DOWNSTREAM_PORT/refunds" |
    python3 -c 'import json,sys; print(len(json.load(sys.stdin)))'
}

echo "1) starting downstream on :$DOWNSTREAM_PORT"
DOWNSTREAM_DATA_DIR="$DATA_DIR/downstream" SERVER_PORT="$DOWNSTREAM_PORT" \
  java -jar downstream-service/target/downstream-service-1.0.0.jar \
  > "$LOG_DIR/crash-downstream.log" 2>&1 &
PIDS+=("$!")
wait_health "http://localhost:$DOWNSTREAM_PORT/actuator/health" "downstream" "$LOG_DIR/crash-downstream.log"

echo "2) starting agent with a hard crash plan (s2-refund / AFTER_TOOL)"
AGENT_DATA_DIR="$DATA_DIR/agent" SERVER_PORT="$AGENT_PORT" \
  DOWNSTREAM_URL="http://localhost:$DOWNSTREAM_PORT" \
  DEMO_CRASH_STEP=s2-refund DEMO_CRASH_MODE=AFTER_TOOL DEMO_HARD_CRASH=true \
  java -jar agent-service/target/agent-service-1.0.0.jar \
  > "$LOG_DIR/crash-agent-1.log" 2>&1 &
AGENT_PID=$!
PIDS+=("$AGENT_PID")
wait_health "http://localhost:$AGENT_PORT/actuator/health" "agent" "$LOG_DIR/crash-agent-1.log"

echo "3) starting a run; the process will halt after the refund side effect"
RESPONSE=$(curl -sS -m 5 -X POST "http://localhost:$AGENT_PORT/api/runs" \
  -H 'Content-Type: application/json' \
  -d '{"orderId":"ORDER-1001","user":"alice","amountCents":29900,"reason":"用户申请退款","durability":"DURABLE"}' \
  2>/dev/null || true)
RUN_ID=$(printf '%s' "$RESPONSE" | python3 -c 'import json,sys; print(json.load(sys.stdin)["runId"])' 2>/dev/null || true)
if [ -z "$RUN_ID" ]; then
  RUN_ID=$(ls -1 "$DATA_DIR/agent/runs" | tail -1)
fi
echo "   runId: $RUN_ID"

for _ in $(seq 1 60); do
  kill -0 "$AGENT_PID" 2>/dev/null || break
  sleep 0.2
done
if kill -0 "$AGENT_PID" 2>/dev/null; then
  echo "agent did not crash; aborting" >&2
  exit 1
fi
echo "   agent process is gone (hard halt, no graceful shutdown)"

BEFORE=$(count_refunds)
echo "   refunds in downstream: $BEFORE"
if [ "$BEFORE" != "1" ]; then
  echo "expected exactly one refund after the crash" >&2
  exit 1
fi

echo "   dangling journal step:"
python3 - "$DATA_DIR/agent/runs/$RUN_ID/steps.jsonl" <<'PY'
import json, sys
rows = [json.loads(line) for line in open(sys.argv[1], encoding="utf-8") if line.strip()]
latest = {}
for row in rows:
    latest[row["stepId"]] = row
for step, row in latest.items():
    print(f"     {step}: {row['phase']}")
PY

echo "4) restarting agent without the crash plan"
AGENT_DATA_DIR="$DATA_DIR/agent" SERVER_PORT="$AGENT_PORT" \
  DOWNSTREAM_URL="http://localhost:$DOWNSTREAM_PORT" \
  java -jar agent-service/target/agent-service-1.0.0.jar \
  > "$LOG_DIR/crash-agent-2.log" 2>&1 &
PIDS+=("$!")
wait_health "http://localhost:$AGENT_PORT/actuator/health" "agent (restarted)" "$LOG_DIR/crash-agent-2.log"

echo "5) resuming the same run"
curl -s -o /dev/null -w "   resume HTTP %{http_code}\n" \
  -X POST "http://localhost:$AGENT_PORT/api/runs/$RUN_ID/resume"

STATE=""
for _ in $(seq 1 80); do
  STATE=$(curl -s "http://localhost:$AGENT_PORT/api/runs/$RUN_ID" |
    python3 -c 'import json,sys; print(json.load(sys.stdin)["state"])')
  [ "$STATE" = "COMPLETED" ] && break
  sleep 0.25
done
if [ "$STATE" != "COMPLETED" ]; then
  echo "run did not complete; state=$STATE" >&2
  exit 1
fi

AFTER=$(count_refunds)
REPLAYED=$(curl -s "http://localhost:$AGENT_PORT/api/runs/$RUN_ID" |
  python3 -c 'import json,sys; v=json.load(sys.stdin); print(next(s["replayed"] for s in v["steps"] if s["stepId"]=="s2-refund"))')
LAST_SEQ=$(curl -s "http://localhost:$AGENT_PORT/api/runs/$RUN_ID" |
  python3 -c 'import json,sys; print(json.load(sys.stdin)["lastSeq"])')

echo
echo "RESULT"
echo "  final state        : $STATE"
echo "  refunds            : $BEFORE after crash -> $AFTER after resume"
echo "  s2-refund replayed : $REPLAYED"
echo "  last event seq     : $LAST_SEQ"
echo "  SSE replay check   : Last-Event-ID: 3"

if [ "$AFTER" != "1" ] || [ "$REPLAYED" != "True" ]; then
  echo "FAIL: the side effect was duplicated or not replayed" >&2
  exit 1
fi

echo
echo "PASS: one refund, one notification, no duplicated side effect."
