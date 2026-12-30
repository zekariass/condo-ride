#!/usr/bin/env bash
# Restores the database beside the running one, to a moment or to the latest possible one, and checks it (runbooks §4).
# Usage: restore.sh ["2027-01-31 08:15:00+03"]
# It changes nothing for the API. The last lines say how to switch over.
set -euo pipefail
cd "$(dirname "$0")"
FILE="${ENV_FILE:-.env}" MOMENT="${1:-}"
value() { sed -n "s/^$1=//p" "$FILE" | tail -1; }
compose() { docker compose --env-file "$FILE" -f compose.yml "$@"; }
export CONDO_VERSION="$(value CONDO_VERSION)"
PROJECT="$(value COMPOSE_PROJECT_NAME)"; PROJECT="${PROJECT:-condoride}"
export POSTGRES_VOLUME="${PROJECT}_postgres-$(date -u +%Y%m%d%H%M%S)"
CHECK="$PROJECT-restored"
STARTED=$SECONDS
TARGET=(--type=default)
[ -z "$MOMENT" ] || TARGET=(--type=time "--target=$MOMENT" --target-action=promote --target-timeline=latest) # latest: also after an earlier restore
DONE=""
finish() {
  docker rm -f "$CHECK" >/dev/null 2>&1 || true
  [ -n "$DONE" ] || docker volume rm "$POSTGRES_VOLUME" >/dev/null 2>&1 || true
}
trap finish EXIT; finish

# What happened in the last minute may still be only on the running database. It also has to write something after the
# moment, or PostgreSQL cannot know that it has reached it.
live() { docker exec "$(docker ps -q -f "label=com.docker.compose.project=$PROJECT" -f label=com.docker.compose.service=postgres)" psql -U postgres -Atc "$1" 2>/dev/null; }
if live 'SELECT pg_current_xact_id()' >/dev/null; then
  LAST="$(live 'SELECT pg_walfile_name(pg_switch_wal())')"
  echo "== Waiting for the running database's log on the backup machine"
  for _ in $(seq 60); do
    [ "$(live "SELECT last_archived_wal >= '$LAST' FROM pg_stat_archiver")" = t ] && break
    sleep 1
  done
  [ "$(live "SELECT last_archived_wal >= '$LAST' FROM pg_stat_archiver")" = t ] || echo "It does not arrive (docker compose logs postgres). The last minutes will be missing." >&2
fi

# The same service on the new volume, with a socket of its own.
run() { compose run -T --no-deps --name "$CHECK" -v /var/run/postgresql "$@"; }
echo "== Restoring into the volume $POSTGRES_VOLUME"
run --rm --entrypoint bash postgres -c 'install -d -o postgres -g postgres /var/lib/postgresql/18 && install -d -m 700 -o postgres -g postgres /var/lib/postgresql/18/docker && exec gosu postgres pgbackrest --stanza=condoride "$@" restore' restore "${TARGET[@]}"
# Nothing of it may reach the backup machine now, but its log must wait and not be dropped: when this becomes the running
# database, it sends the beginning of its own history first. Without that, no later moment could be restored.
run -d postgres postgres -carchive_mode=on -carchive_command=false >/dev/null
until [ "$(docker exec "$CHECK" psql -U postgres -d condoride -Atc 'SELECT pg_is_in_recovery()' 2>/dev/null)" = f ]; do
  [ -n "$(docker ps -q -f "name=^$CHECK\$")" ] || { docker logs --tail 20 "$CHECK"; echo "The restored database does not start. 'recovery ended before configured recovery target': the backup machine has nothing after that moment; without a moment, it restores all there is." >&2; exit 1; }
  sleep 1
done
echo "== Restored after $((SECONDS - STARTED)) s. Checks: every number must be 0"
BAD=0
for rules in ../backup/verify.sql ../load/check.sql; do
  docker exec -i "$CHECK" psql -v ON_ERROR_STOP=1 -U postgres -d condoride < "$rules"
  BAD=$((BAD + $(docker exec -i "$CHECK" psql -v ON_ERROR_STOP=1 -U postgres -d condoride -At -F' ' < "$rules" | awk '{sum += $NF} END {print sum + 0}')))
done
echo "Newest change in it: $(docker logs "$CHECK" 2>&1 | sed -n 's/.*last completed transaction was at log time //p' | tail -1)"
docker stop -t 60 "$CHECK" >/dev/null
[ "$BAD" = 0 ] || { echo "The checks found $BAD problems. Do not switch over." >&2; exit 1; }
DONE=1
cat <<END
== To switch over
  docker compose stop api-1 api-2 postgres backup
  put POSTGRES_VOLUME=$POSTGRES_VOLUME into $FILE
  ./deploy.sh
The old database stays in its volume. If it was only a rehearsal: docker volume rm $POSTGRES_VOLUME
END
