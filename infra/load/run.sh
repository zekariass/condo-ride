#!/usr/bin/env bash
# Load test of the API at a simulated morning peak. Needs JDK 25, Node, and Docker with redis and s3 of infra/docker-compose.yml up.
#   infra/load/run.sh             a minute at the peak of the pilot, times five
#   SCALE=2 infra/load/run.sh     twice that; SECONDS_AT_PEAK=300 for longer; KEEP=1 keeps the database server for a look at it
# It starts a database server of its own (condo-ride-load-db, port 55434) and never touches the development data.
# The results are only worth something when nothing else keeps the machine busy.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
OUT="$ROOT/infra/load/out"
DB=condo-ride-load-db
DB_PORT=55434
POSTGIS="imresamu/postgis:18-3.6.1-bookworm"
PORT="${PORT:-8096}"
K6="grafana/k6:1.8.3"

psql() { docker exec -i "$DB" psql -U condoride -d condoride "$@"; }
say() { printf '\n== %s\n' "$*"; }

if lsof -nP -iTCP:"$PORT" -sTCP:LISTEN >/dev/null; then echo "Port $PORT is in use; choose another with PORT=." >&2; exit 1; fi
mkdir -p "$OUT"

API_PID=""
finish() {
  [ -z "$API_PID" ] || kill "$API_PID" 2>/dev/null || true
  [ -z "$API_PID" ] || wait "$API_PID" 2>/dev/null || true
  [ -n "${KEEP:-}" ] || docker rm -fv "$DB" >/dev/null 2>&1 || true
  # Tokens and codes of people who do not exist, but there is no reason to keep them.
  rm -f "$OUT/data.json" "$OUT/pins.sql"
}
trap finish EXIT

say "Building the API"
(cd "$ROOT/condo-backend-api" && ./mvnw -q -B -DskipTests package)
JAR="$(ls "$ROOT"/condo-backend-api/target/condo-backend-api-*.jar | grep -v original | head -1)"

say "A new database server"
docker rm -fv "$DB" >/dev/null 2>&1 || true
docker run -d --name "$DB" -p "127.0.0.1:$DB_PORT:5432" -e POSTGRES_USER=condoride -e POSTGRES_PASSWORD=condoride "$POSTGIS" \
  -c shared_buffers=512MB -c effective_cache_size=1GB -c max_wal_size=4GB -c random_page_cost=1.1 \
  -c shared_preload_libraries=pg_stat_statements >/dev/null
# The image restarts the server once while it prepares the data folder.
until [ "$(docker logs "$DB" 2>&1 | grep -c 'ready to accept connections')" -ge 2 ] && psql -qAtc "SELECT 1" >/dev/null 2>&1; do sleep 1; done

CONDO_JWT_SIGNING_JWK="$(node -e '
  const { privateKey } = require("node:crypto").generateKeyPairSync("ec", { namedCurve: "P-256" });
  console.log(JSON.stringify({ ...privateKey.export({ format: "jwk" }), kid: "load", use: "sig" }))')"
export CONDO_JWT_SIGNING_JWK
export LOAD_ISSUER="https://api.condoride.et" LOAD_PIN_CONTEXT="booking.bookings.boarding_pin:"
# The public development key (application-local.yaml).
export LOAD_DATA_KEY="TE9DQUwtREVWLU9OTFktZGF0YS1lbmNyeXB0aW9uISE="

SERVER_PORT="$PORT" SPRING_PROFILES_ACTIVE=local CONDO_ROUTING_PROVIDER=straight-line LOGGING_LEVEL_COM_CONDORIDE=WARN \
  SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:$DB_PORT/condoride" SPRING_DATA_REDIS_URL="redis://127.0.0.1:56379/5" \
  "${JAVA_HOME:?set JAVA_HOME to a JDK 25}/bin/java" -Xmx1g -jar "$JAR" > "$OUT/api.log" 2>&1 &
API_PID=$!
for _ in $(seq 120); do
  curl -fs "http://127.0.0.1:$PORT/actuator/health" >/dev/null && break
  kill -0 "$API_PID" 2>/dev/null || { tail -30 "$OUT/api.log"; exit 1; }
  sleep 1
done
# The local profile adds its sample prices a moment after it is ready.
until [ "$(psql -Atc "SELECT count(*) FROM pricing.commission_rules WHERE status = 'ACTIVE'")" -gt 0 ]; do sleep 1; done

say "600 drivers, 10,000 passengers, 74,000 rides"
time psql -q1 < "$ROOT/infra/load/seed.sql"
node "$ROOT/infra/load/prepare.mjs" "$OUT" "$DB"
psql -q < "$OUT/pins.sql"

psql -qc "CREATE EXTENSION pg_stat_statements" >/dev/null

say "The peak"
status=0
docker run --rm -v "$ROOT/infra/load:/load:ro" -v "$OUT:/data" -e API="http://host.docker.internal:$PORT" -e SCALE="${SCALE:-1}" \
  -e SECONDS="${SECONDS_AT_PEAK:-60}" "$K6" run --quiet --summary-export /data/summary.json /load/peak.js 2>&1 | tee "$OUT/k6.log" || status=1

say "Where the database spent its time"
psql -c "SELECT calls, round(mean_exec_time::numeric, 1) AS mean_ms, round(max_exec_time::numeric) AS max_ms,
  round((100 * total_exec_time / sum(total_exec_time) OVER ())::numeric, 1) AS percent, left(regexp_replace(query, '\\s+', ' ', 'g'), 110) AS query
  FROM pg_stat_statements WHERE dbid = (SELECT oid FROM pg_database WHERE datname = 'condoride') ORDER BY total_exec_time DESC LIMIT 12"

say "Afterwards"
sleep 30
psql < "$ROOT/infra/load/check.sql"
broken="$(psql -At -F' ' < "$ROOT/infra/load/check.sql" | awk '{sum += $NF} END {print sum}')"
[ "$broken" = 0 ] || status=1
echo "Errors in the API's log: $(grep -cE ' (ERROR|WARN) ' "$OUT/api.log" || true) (infra/load/out/api.log)"
exit $status
