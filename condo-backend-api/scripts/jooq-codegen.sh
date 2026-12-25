#!/usr/bin/env bash
# Regenerates the jOOQ classes in src/main/jooq from the Flyway migrations.
#
# It recreates a throwaway database (condoride_codegen) on the local PostGIS container,
# applies every migration with Flyway and lets jOOQ read the result. Commit the output
# together with the migration. CI runs this script and fails if the checked-in code differs.
#
# Environment (defaults match infra/docker-compose.yml):
#   CODEGEN_PG_HOST, CODEGEN_PG_PORT, CODEGEN_PG_USER, CODEGEN_PG_PASSWORD, CODEGEN_DB
set -euo pipefail

cd "$(dirname "$0")/.."

HOST="${CODEGEN_PG_HOST:-127.0.0.1}"
PORT="${CODEGEN_PG_PORT:-55432}"
USER_NAME="${CODEGEN_PG_USER:-condoride}"
PASSWORD="${CODEGEN_PG_PASSWORD:-condoride}"
DB="${CODEGEN_DB:-condoride_codegen}"   # override when two checkouts regenerate at the same time

export PGPASSWORD="$PASSWORD"
psql -h "$HOST" -p "$PORT" -U "$USER_NAME" -d postgres -v ON_ERROR_STOP=1 -q \
  -c "DROP DATABASE IF EXISTS $DB WITH (FORCE)" \
  -c "CREATE DATABASE $DB"

rm -rf src/main/jooq
./mvnw -q -B -Pjooq-codegen generate-sources \
  -Dcodegen.db.url="jdbc:postgresql://$HOST:$PORT/$DB" \
  -Dcodegen.db.user="$USER_NAME" \
  -Dcodegen.db.password="$PASSWORD"

echo "jOOQ classes regenerated in src/main/jooq"
