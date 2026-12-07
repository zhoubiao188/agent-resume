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
GATEWAY_PORT="${GATEWAY_PORT:-8080}"
WEB_PORT="${WEB_PORT:-5173}"
DATA_DIR="${DATA_DIR:-$ROOT/data/demo}"
LOG_DIR="$ROOT/logs"
mkdir -p "$DATA_DIR" "$LOG_DIR"

PIDS=()
cleanup() {
  printf '\nstopping demo services...\n'
  for pid in "${PIDS[@]:-}"; do
    kill "$pid" 2>/dev/null || true
  done
  wait 2>/dev/null || true
}
trap cleanup EXIT INT TERM

port_busy() {
  lsof -nP -iTCP:"$1" -sTCP:LISTEN >/dev/null 2>&1
}

for port in "$AGENT_PORT" "$DOWNSTREAM_PORT" "$GATEWAY_PORT" "$WEB_PORT"; do
  if port_busy "$port"; then
    echo "port $port is already in use; override with AGENT_PORT/DOWNSTREAM_PORT/GATEWAY_PORT/WEB_PORT" >&2
    exit 1
  fi
done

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

echo "starting downstream on :$DOWNSTREAM_PORT"
DOWNSTREAM_DATA_DIR="$DATA_DIR/downstream" SERVER_PORT="$DOWNSTREAM_PORT" \
  java -jar downstream-service/target/downstream-service-1.0.0.jar \
  > "$LOG_DIR/downstream.log" 2>&1 &
PIDS+=("$!")
wait_health "http://localhost:$DOWNSTREAM_PORT/actuator/health" "downstream" "$LOG_DIR/downstream.log"

echo "starting agent on :$AGENT_PORT"
AGENT_DATA_DIR="$DATA_DIR/agent" SERVER_PORT="$AGENT_PORT" \
  DOWNSTREAM_URL="http://localhost:$DOWNSTREAM_PORT" \
  java -jar agent-service/target/agent-service-1.0.0.jar \
  > "$LOG_DIR/agent.log" 2>&1 &
PIDS+=("$!")
wait_health "http://localhost:$AGENT_PORT/actuator/health" "agent" "$LOG_DIR/agent.log"

echo "starting gateway on :$GATEWAY_PORT"
AGENT_URI="http://localhost:$AGENT_PORT" DOWNSTREAM_URI="http://localhost:$DOWNSTREAM_PORT" \
  SERVER_PORT="$GATEWAY_PORT" java -jar gateway/target/gateway-1.0.0.jar \
  > "$LOG_DIR/gateway.log" 2>&1 &
PIDS+=("$!")
wait_health "http://localhost:$GATEWAY_PORT/actuator/health" "gateway" "$LOG_DIR/gateway.log"

if [ ! -d web-react/node_modules ]; then
  echo "installing frontend dependencies..."
  (cd web-react && npm install --no-audit --no-fund)
fi
echo "starting React console on :$WEB_PORT"
(cd web-react && VITE_PROXY_TARGET="http://localhost:$GATEWAY_PORT" \
  npm run dev -- --port "$WEB_PORT" --host 127.0.0.1) \
  > "$LOG_DIR/web.log" 2>&1 &
PIDS+=("$!")

cat <<EOF

  React console : http://127.0.0.1:$WEB_PORT
  Gateway       : http://localhost:$GATEWAY_PORT
  Agent API     : http://localhost:$AGENT_PORT
  Downstream    : http://localhost:$DOWNSTREAM_PORT

  Logs: $LOG_DIR
  Press Ctrl-C to stop everything.

EOF

wait
