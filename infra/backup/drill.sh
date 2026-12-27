#!/usr/bin/env bash
# Rehearsal of the worst day (runbooks §4): a backup, more writes, somebody deletes the wrong rows, the server dies, and
# the database comes back as it was one second before the mistake. Needs JDK 25 and Docker with redis and s3 of
# infra/docker-compose.yml up. Uses only containers and volumes of its own (condo-ride-drill-*) and removes them.
# To check a real restored database, run verify.sql and infra/load/check.sql on it.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
POSTGIS="imresamu/postgis:18-3.6.1-bookworm"
MAIN=condo-ride-drill-main RESTORED=condo-ride-drill-restored VAULT=condo-ride-drill-vault DATA=condo-ride-drill-data
DB_PORT=55435 PORT="${PORT:-8097}"
OUT="$(mktemp -d)"
API_PID=""

say() { printf '\n== %s\n' "$*"; }
main() { docker exec -i "$MAIN" psql -v ON_ERROR_STOP=1 -U condoride -d condoride "$@"; }
restored() { docker exec -i "$RESTORED" psql -v ON_ERROR_STOP=1 -U condoride -d condoride "$@"; }
fail() { echo "FAILED: $*" >&2; exit 1; }
remove() { docker rm -fv "$MAIN" "$RESTORED" >/dev/null 2>&1 || true; docker volume rm -f "$VAULT" "$DATA" >/dev/null 2>&1 || true; }
stop_api() { [ -z "$API_PID" ] || { kill "$API_PID" 2>/dev/null || true; wait "$API_PID" 2>/dev/null || true; API_PID=""; }; }
finish() { stop_api; remove; rm -rf "$OUT"; }
trap finish EXIT

ready() { # container: the image restarts a new server once, so ask over TCP
  for _ in $(seq 120); do docker exec "$1" pg_isready -q -h 127.0.0.1 -U condoride -d condoride && return; sleep 1; done
  docker logs --tail 30 "$1"; fail "$1 does not start"
}

start_api() {
  SERVER_PORT="$PORT" SPRING_PROFILES_ACTIVE=local CONDO_ROUTING_PROVIDER=straight-line \
    SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:$DB_PORT/condoride" SPRING_DATA_REDIS_URL="redis://127.0.0.1:56379/6" \
    "${JAVA_HOME:?set JAVA_HOME to a JDK 25}/bin/java" -Xmx768m -jar "$JAR" > "$OUT/api.log" 2>&1 &
  API_PID=$!
  for _ in $(seq 120); do
    curl -fs "http://127.0.0.1:$PORT/actuator/health" >/dev/null && return
    kill -0 "$API_PID" 2>/dev/null || break
    sleep 1
  done
  tail -30 "$OUT/api.log"; fail "the API does not start"
}

# Rows of every table, except what the server itself keeps writing (Quartz, delivered events).
COUNTS="SELECT format('SELECT %L, count(*) FROM %I.%I', schemaname || '.' || tablename, schemaname, tablename) FROM pg_tables
  WHERE schemaname NOT IN ('pg_catalog', 'information_schema', 'quartz', 'drill') ORDER BY 1"

if lsof -nP -iTCP:"$PORT" -sTCP:LISTEN >/dev/null; then fail "port $PORT is in use; choose another with PORT="; fi
JAR="$(ls "$ROOT"/condo-backend-api/target/condo-backend-api-*.jar 2>/dev/null | grep -v original | head -1 || true)"
[ -n "$JAR" ] || { say "Building the API"; (cd "$ROOT/condo-backend-api" && ./mvnw -q -B -DskipTests package)
  JAR="$(ls "$ROOT"/condo-backend-api/target/condo-backend-api-*.jar | grep -v original | head -1)"; }

say "A database server that archives its log"
remove
docker volume create "$VAULT" >/dev/null; docker volume create "$DATA" >/dev/null
docker run --rm -v "$VAULT:/vault" -v "$DATA:/data" "$POSTGIS" sh -c 'mkdir -p /vault/wal && chown -R postgres:postgres /vault /data && chmod 700 /data'
docker run -d --name "$MAIN" -p "127.0.0.1:$DB_PORT:5432" -v "$VAULT:/vault" -e POSTGRES_USER=condoride -e POSTGRES_PASSWORD=condoride \
  "$POSTGIS" -c archive_mode=on -c archive_command='test ! -f /vault/wal/%f && cp %p /vault/wal/%f' -c archive_timeout=60 >/dev/null
ready "$MAIN"
start_api
until [ "$(main -Atc "SELECT count(*) FROM pricing.commission_rules WHERE status = 'ACTIVE'")" -gt 0 ]; do sleep 1; done
stop_api
main -q1 < "$ROOT/infra/load/seed.sql" >/dev/null
echo "$(main -Atc "SELECT pg_size_pretty(pg_database_size('condoride')) || ', ' || (SELECT count(*) FROM booking.bookings) || ' bookings'")"

say "The backup"
time docker exec -u postgres "$MAIN" pg_basebackup -U condoride -D /vault/base -c fast -X stream

say "Life goes on: people cancel, a mark every half second"
main -q -c "CREATE SCHEMA drill" -c "CREATE TABLE drill.marks (n int PRIMARY KEY, at timestamptz NOT NULL DEFAULT clock_timestamp())"
main -q1 <<'SQL' || fail "the drill no longer fits the schema"
CREATE TEMP TABLE gone AS SELECT id, ride_id FROM booking.bookings WHERE status = 'CONFIRMED' ORDER BY id LIMIT 500;
UPDATE booking.bookings SET status = 'CANCELLED', cancelled_at = now(), cancelled_by_type = 'PASSENGER' WHERE id IN (SELECT id FROM gone);
UPDATE booking.booking_segment_allocations SET status = 'RELEASED', released_at = now() WHERE booking_id IN (SELECT id FROM gone);
UPDATE ride.ride_segments s SET seats_reserved = (SELECT coalesce(sum(a.seats), 0) FROM booking.booking_segment_allocations a
  WHERE a.ride_id = s.ride_id AND a.segment_seq = s.seq AND a.status = 'ACTIVE') WHERE ride_id IN (SELECT ride_id FROM gone);
SQL
for n in $(seq 10); do main -qc "INSERT INTO drill.marks (n) VALUES ($n)"; sleep 0.5; done
main -At -c "$COUNTS" | sed 's/$/;/' | main -At > "$OUT/before"
MOMENT="$(main -Atc "SELECT clock_timestamp()")"
sleep 1

say "The mistake (after $MOMENT)"
main -qc "INSERT INTO drill.marks (n) VALUES (11)"
main -c "DELETE FROM booking.booking_segment_allocations"
# In production the last minute may still be on the server; archive_timeout is the most that a dead server takes with it.
main -qc "SELECT pg_switch_wal()" >/dev/null
until [ "$(main -Atc "SELECT archived_count > 0 AND last_archived_wal >= pg_walfile_name(pg_current_wal_lsn() - 16777216) FROM pg_stat_archiver")" = t ]; do sleep 1; done
docker kill "$MAIN" >/dev/null

say "The restore, to $MOMENT"
STARTED=$SECONDS
docker run --rm -u postgres -v "$VAULT:/vault:ro" -v "$DATA:/data" "$POSTGIS" sh -c 'mkdir -p /data/18 && cp -a /vault/base /data/18/docker && touch /data/18/docker/recovery.signal'
docker rm -f "$MAIN" >/dev/null
docker run -d --name "$RESTORED" -p "127.0.0.1:$DB_PORT:5432" -v "$VAULT:/vault:ro" -v "$DATA:/var/lib/postgresql" "$POSTGIS" \
  -c restore_command='cp /vault/wal/%f %p' -c recovery_target_time="$MOMENT" -c recovery_target_action=promote >/dev/null
ready "$RESTORED"
until [ "$(restored -Atc "SELECT pg_is_in_recovery()")" = f ]; do sleep 1; done
echo "The database takes writes again after $((SECONDS - STARTED)) s."

say "Is everything there?"
[ "$(restored -Atc "SELECT string_agg(n::text, ',' ORDER BY n) FROM drill.marks")" = "1,2,3,4,5,6,7,8,9,10" ] || fail "marks lost, or the mistake came along"
restored -At -c "$COUNTS" | sed 's/$/;/' | restored -At > "$OUT/after"
diff "$OUT/before" "$OUT/after" || fail "tables differ"
echo "$(wc -l < "$OUT/after" | tr -d ' ') tables with the same number of rows as before the mistake, all 10 marks, none after it"
restored < "$ROOT/infra/backup/verify.sql"
restored < "$ROOT/infra/load/check.sql"
for rules in backup/verify.sql load/check.sql; do
  [ "$(restored -At -F' ' < "$ROOT/infra/$rules" | awk '{sum += $NF} END {print sum}')" = 0 ] || fail "$rules"
done

say "The API on the restored database"
start_api
echo "Up. From the crash to an API that answers: $((SECONDS - STARTED)) s."
say "Passed"
