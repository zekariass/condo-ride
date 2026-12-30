#!/usr/bin/env bash
# Starts everything, or replaces it with another version, without a moment when the API does not answer (runbooks §12).
# Usage: deploy.sh [version]     Back to the version before: the same command with its name. The schema stays.
# WATCH=<seconds> between the two instances of the API (usual: 300), to look at the log of the new one.
set -euo pipefail
cd "$(dirname "$0")"
FILE="${ENV_FILE:-.env}"
value() { sed -n "s/^$1=//p" "$FILE" | tail -1; }
compose() { docker compose --env-file "$FILE" -f compose.yml "$@"; }
say() { printf '\n== %s\n' "$*"; }

BEFORE="$(value CONDO_VERSION)"
export CONDO_VERSION="${1:-$BEFORE}"
[ -n "$CONDO_VERSION" ] || { echo "Which version? deploy.sh <version> (images.sh says it)" >&2; exit 1; }
PREFIX="$(value IMAGE_PREFIX)"
for image in "api:$CONDO_VERSION" "admin:$CONDO_VERSION" "website:$CONDO_VERSION" postgres:18-1; do
  docker image inspect "$PREFIX/$image" >/dev/null 2>&1 || docker pull -q "$PREFIX/$image"
done

# The instances that get requests. The proxy sees the new file within two seconds.
serve() {
  { echo "# Written by deploy.sh."
    echo "http: { services: { api: { loadBalancer: {"
    echo "  healthCheck: { path: /actuator/health/readiness, interval: 5s, timeout: 3s },"
    printf '  servers: ['; for name in "$@"; do printf '{ url: "http://%s:8095" }, ' "$name"; done; echo '] } } } }'
  } > proxy/.servers.new
  mv proxy/.servers.new proxy/servers.yml
}
ready() { [ "$(docker inspect -f '{{.State.Health.Status}}' "$(compose ps -q "$1" 2>/dev/null)" 2>/dev/null)" = healthy ]; }

say "Database, storage, Redis"
compose up -d --wait postgres redis s3
echo "s3.bucket.create -name condoride-private" | compose exec -T s3 weed shell >/dev/null 2>&1 || true
compose exec -T s3 sh -c 'echo s3.bucket.list | weed shell 2>/dev/null' | grep -q condoride-private || { echo "The storage has no bucket" >&2; exit 1; }
compose up -d osrm backup files-backup alloy loki prometheus alertmanager grafana

say "Migration"
if ! LOG="$(compose run --rm -T migrate 2>&1)"; then
  tail -30 <<< "$LOG" >&2
  echo "The migration failed. The version before still runs." >&2; exit 1
fi
grep -oE 'Successfully applied [^"]*|Schema [^"]* is up to date[^"]*' <<< "$LOG" || true

for one in api-1 api-2; do
  other=api-1; [ "$one" = api-1 ] && other=api-2
  say "$one -> $CONDO_VERSION"
  if ready "$other"; then
    serve "$other"
    # Requests on their way come to an end.
    if ready "$one"; then sleep "${DRAIN:-10}"; fi
  fi
  if ! compose up -d --no-deps --wait "$one"; then
    compose logs --no-log-prefix --tail 20 "$one" >&2
    compose stop "$one"
    echo "$one does not become ready, so it was stopped.$(ready "$other" && echo " $other still serves everybody.") Back: ./deploy.sh ${BEFORE:-<version>}" >&2
    exit 1
  fi
  if ready "$other"; then serve api-1 api-2; else serve "$one"; fi
  if [ "$one" = api-1 ]; then
    compose up -d --no-deps proxy
    if [ -n "$BEFORE" ] && [ "$BEFORE" != "$CONDO_VERSION" ]; then
      echo "Watching the log of $one for ${WATCH:-300} s."
      sleep "${WATCH:-300}"
      if compose logs --no-log-prefix "$one" | grep -q '"message":"Unhandled exception'; then
        serve "$other"
        echo "$one has unhandled exceptions, so $other alone serves everybody. Back: ./deploy.sh $BEFORE" >&2; exit 1
      fi
    fi
  fi
done

say "Console and website"
compose up -d --no-deps --wait admin website
sed -i.bak "s/^CONDO_VERSION=.*/CONDO_VERSION=$CONDO_VERSION/" "$FILE" && rm -f "$FILE.bak"
echo "$(date -u +%FT%TZ) $CONDO_VERSION" >> "$(dirname "$FILE")/deployments.log"
compose ps --format 'table {{.Service}}\t{{.Image}}\t{{.Status}}'
echo "Version $CONDO_VERSION runs.${BEFORE:+ Before: $BEFORE.}"
