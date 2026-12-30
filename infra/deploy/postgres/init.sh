#!/bin/bash
# Runs once, in an empty database server. The API is no superuser: it owns its database and nothing else.
set -euo pipefail
psql -v ON_ERROR_STOP=1 -v password="$CONDO_DB_PASSWORD" -U postgres <<'SQL'
CREATE ROLE condoride LOGIN PASSWORD :'password';
CREATE DATABASE condoride OWNER condoride;
\connect condoride
-- Only a superuser may add these; the migration V1 then finds it there.
CREATE EXTENSION postgis;
SQL
