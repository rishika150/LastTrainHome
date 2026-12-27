#!/usr/bin/env bash
# Runs the browser tests against the real backend and database.
# Everything has its own ports and its own database, so a development setup can keep running.
# Arguments are passed on to Playwright, for example: scripts/e2e.sh --headed group.spec.ts
set -euo pipefail
cd "$(dirname "$0")/.."

export COMPOSE_PROJECT_NAME=last-train-home-e2e
export DATABASE_PORT=5434 PORT=8190 MANAGEMENT_PORT=8191 WEB_PORT=5174
# Otherwise the tests could talk to a program that was already there.
for port in "$DATABASE_PORT" "$PORT" "$MANAGEMENT_PORT" "$WEB_PORT"; do
  if nc -z localhost "$port" 2>/dev/null; then
    echo "Port $port is already in use" >&2
    exit 1
  fi
done
DATABASE_PASSWORD=$(openssl rand -hex 16)
export DATABASE_PASSWORD
export API_URL=http://localhost:$PORT WEB_URL=http://localhost:$WEB_PORT
logs=$(mktemp -d)
pids=()

stop() {
  set +e # A stopped program reports an error, and the rest must still be removed.
  for pid in "${pids[@]:-}"; do [ -n "$pid" ] && kill "$pid" 2>/dev/null && wait "$pid" 2>/dev/null; done
  docker compose down --volumes >/dev/null 2>&1
}
trap stop EXIT

# wait_for <address> <process> <log>
wait_for() {
  for _ in $(seq 1 120); do
    curl -sf -o /dev/null "$1" && return
    kill -0 "$2" 2>/dev/null || break
    sleep 0.5
  done
  echo "$1 did not start. The end of $3:" >&2
  tail -20 "$3" >&2
  exit 1
}

echo "Starting the database, the backend and the frontend…"
docker compose up --detach --wait database >"$logs/database.log" 2>&1 || { cat "$logs/database.log" >&2; exit 1; }
(cd backend && ./mvnw -B -q package -DskipTests)
(cd frontend && npm run --silent build >"$logs/build.log" 2>&1) || { cat "$logs/build.log" >&2; exit 1; }

# The tests are far busier than one person would be, so the limits are raised.
(
  cd backend
  SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:$DATABASE_PORT/lasttrainhome \
    WEB_FRONTENDURL=$WEB_URL WEB_CREATELIMIT=10000 WEB_JOINLIMIT=10000 WEB_PLANLIMIT=10000 GROUPS_SIMULTANEOUSPLANS=16 \
    exec java -jar target/last-train-home-0.1.0-SNAPSHOT.jar --spring.profiles.active=local
) >"$logs/backend.log" 2>&1 &
pids+=($!)
wait_for "$API_URL/readyz" $! "$logs/backend.log"

(cd frontend && exec node node_modules/vite/bin/vite.js preview --port "$WEB_PORT") >"$logs/frontend.log" 2>&1 &
pids+=($!)
wait_for "$WEB_URL" $! "$logs/frontend.log"

cd frontend
npx playwright test "$@"
