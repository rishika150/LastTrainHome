#!/usr/bin/env bash
# Measures the running application with k6, on a synthetic network of 300 stations.
# It starts its own database and backend on their own ports, and removes them afterwards.
#
#   K6=path/to/k6 scripts/load-test.sh results.json
#
# LEVELS and STAGE_SECONDS choose the numbers of simultaneous users and the time for each. The backend's
# limits for one address are raised, because all users share one here. LIMITED=true keeps them.
set -euo pipefail
result=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
cd "$(dirname "$0")/.."

export COMPOSE_PROJECT_NAME=last-train-home-load
export DATABASE_PORT=5435 PORT=8290 MANAGEMENT_PORT=8291
# Otherwise the tests could talk to a program that was already there.
for port in "$DATABASE_PORT" "$PORT" "$MANAGEMENT_PORT"; do
  if nc -z localhost "$port" 2>/dev/null; then
    echo "Port $port is already in use" >&2
    exit 1
  fi
done
DATABASE_PASSWORD=$(openssl rand -hex 16)
export DATABASE_PASSWORD
work=$(mktemp -d)
pids=()

stop() {
  set +e # A stopped program reports an error, and the rest must still be removed.
  for pid in "${pids[@]:-}"; do [ -n "$pid" ] && kill "$pid" 2>/dev/null && wait "$pid" 2>/dev/null; done
  docker compose down --volumes >/dev/null 2>&1
}
trap stop EXIT

BENCHMARK_MAIN=com.lasttrainhome.benchmark.NetworkFile scripts/benchmark.sh "$work/network.zip" "${STATIONS:-300}"
docker compose up --detach --wait database >"$work/database.log" 2>&1 || { cat "$work/database.log" >&2; exit 1; }
(cd backend && ./mvnw -B -q package -DskipTests)

if [ "${LIMITED:-false}" != true ]; then
  export WEB_CREATELIMIT=1000000 WEB_JOINLIMIT=1000000 WEB_PLANLIMIT=1000000
fi
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:$DATABASE_PORT/lasttrainhome TIMETABLE_FILE=$work/network.zip \
  java "-Xmx${HEAP:-1g}" -jar backend/target/last-train-home-0.1.0-SNAPSHOT.jar --spring.profiles.active=local \
  >"$work/backend.log" 2>&1 &
pids+=($!)
backend=$!
for _ in $(seq 1 120); do
  curl -sf -o /dev/null "http://localhost:$PORT/readyz" && break
  kill -0 "$backend" 2>/dev/null || { tail -20 "$work/backend.log" >&2; exit 1; }
  sleep 0.5
done

# The processor use of the backend in per cent of one core, and its memory, once a second.
(while sleep 1; do echo "$(date +%s) $(ps -o %cpu=,rss= -p "$backend")"; done) >"$work/usage.txt" &
pids+=($!)

API_URL=http://localhost:$PORT RESULT_FILE=$result "${K6:-k6}" run --quiet benchmarks/load/planning.js

metric() { curl -s "http://localhost:$MANAGEMENT_PORT/actuator/metrics/$1" | python3 -c "
import json, sys
text = sys.stdin.read()
print('$1', json.loads(text)['measurements'] if text else 'not available')"; }
{
  awk '{ cpu += $2; if ($2 > top) top = $2; if ($3 > rss) rss = $3 } END { printf "processor: %.0f%% of one core on average, %.0f%% at most; memory: %.0f MB at most\n", cpu / NR, top, rss / 1024 }' "$work/usage.txt"
  for name in jvm.gc.pause jvm.gc.memory.allocated jvm.memory.used planning.duration ${METRICS:-}; do metric "$name"; done
  echo "errors in the log: $(grep -c ' ERROR ' "$work/backend.log" || true)"
} | tee "${result%.json}.txt"
