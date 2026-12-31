#!/usr/bin/env bash
# Rehearsal of the server on one machine: starts all of compose.yml with a certificate and a backup machine of its own,
# then checks what matters: who gets in, limits, uploads, alerts, a backup that can be restored, and a new version while
# people use the old one. Needs Docker with about 6 GB, curl, openssl. Removes everything it made; KEEP=1 leaves it.
# Not on a real server: it uses the same addresses inside Docker.
set -euo pipefail
cd "$(dirname "$0")"
[ -z "$(docker ps -q -f label=com.docker.compose.project=condoride)" ] || { echo "Condo Ride runs here for real." >&2; exit 1; }
PROJECT=condoride-rehearsal OUT="${OUT:-$(mktemp -d)}" STARTED=$SECONDS
export ENV_FILE="$OUT/env"
[ ! -e proxy/servers.yml ] || cp proxy/servers.yml "$OUT/servers.before"
compose() { docker compose --env-file "$ENV_FILE" -f compose.yml "$@"; }
say() { printf '\n== [%s s] %s\n' "$((SECONDS - STARTED))" "$*"; }
fail() { echo "FAILED: $*" >&2; exit 1; }
finish() {
  local code=$?
  if [ -n "${KEEP:-}" ]; then echo "Left running. ENV_FILE=$ENV_FILE"; exit $code; fi
  docker rm -fv "$PROJECT-backup-machine" >/dev/null 2>&1 || true
  [ ! -e "$ENV_FILE" ] || CONDO_VERSION=1 compose --profile steps down -v --remove-orphans >/dev/null 2>&1 || true
  docker volume ls -q -f "name=^${PROJECT}_" | xargs docker volume rm >/dev/null 2>&1 || true
  rm -f proxy/servers.yml; [ ! -e "$OUT/servers.before" ] || cp "$OUT/servers.before" proxy/servers.yml
  rm -rf "$OUT"
  exit $code
}
trap finish EXIT

say "Settings, a certificate, a backup machine"
mkdir -p "$OUT"/{tls,ssh,alerts}
./init-env.sh staging condoride.test >/dev/null
cat >> "$ENV_FILE" <<END
COMPOSE_PROJECT_NAME=$PROJECT
IMAGE_PREFIX=condo-rehearsal
TLS=files
TLS_DIR=$OUT/tls
EXTRA_CA=/tls/cert.pem
HTTP_BIND=127.0.0.1:8880
HTTPS_BIND=127.0.0.1:8443
PUBLIC_HTTPS_PORT=:8443
PUBLIC_PORT_SUFFIX=:8443
GRAFANA_PORT=3390
API_MEMORY=900m
PG_SHARED_BUFFERS=128MB
PG_CACHE=512MB
BACKUP_SFTP_HOST=backup-machine
BACKUP_SFTP_USER=condoride
BACKUP_PATH=/home/condoride/backup
BACKUP_SSH_DIR=$OUT/ssh
ALERTMANAGER_CONFIG=$OUT/alertmanager.yml
ALERT_SECRETS_DIR=$OUT/alerts
CONDO_BOOTSTRAP_ADMIN_EMAIL=admin@condoride.test
CONDO_BOOTSTRAP_ADMIN_PASSWORD=rehearsal-of-the-server
CONDO_BOOTSTRAP_ADMIN_FULL_NAME=Rehearsal
END
[ ! -d "$OUT/osrm" ] || echo "OSRM_DATA=$OUT/osrm" >> "$ENV_FILE"
echo '{ route: { receiver: nobody, group_wait: 1s }, receivers: [{ name: nobody }] }' > "$OUT/alertmanager.yml"
openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -nodes -days 2 -subj /CN=rehearsal -keyout "$OUT/tls/key.pem" -out "$OUT/tls/cert.pem" \
  -addext "subjectAltName=DNS:condoride.test,DNS:*.condoride.test" 2>/dev/null
ssh-keygen -q -t ed25519 -N '' -f "$OUT/ssh/id"
chmod -R a+rX "$OUT"; chmod a+r "$OUT/ssh/id" "$OUT/tls/key.pem"
value() { sed -n "s/^$1=//p" "$ENV_FILE" | tail -1; }

if [ -z "${BUILT:-}" ]; then
  say "Images"
  ALLOW_CHANGES=1 VERSION=1 PLATFORM="linux/$(docker version -f '{{.Server.Arch}}')" ./images.sh
fi
for name in api admin website; do docker tag "condo-rehearsal/$name:1" "condo-rehearsal/$name:2"; done
CONDO_VERSION=1 compose up --no-start postgres >/dev/null 2>&1
printf 'FROM alpine:3.23\nRUN apk add --no-cache openssh-server openssh-sftp-server && ssh-keygen -A && adduser -D condoride && passwd -u condoride 2>/dev/null; mkdir -p /home/condoride/backup && chown condoride /home/condoride/backup\nCMD ["/usr/sbin/sshd", "-D", "-e"]\n' \
  | docker build -q -t condo-rehearsal/backup-machine - >/dev/null
docker run -d --name "$PROJECT-backup-machine" --network "${PROJECT}_outside" --network-alias backup-machine condo-rehearsal/backup-machine >/dev/null
docker exec -i -u condoride "$PROJECT-backup-machine" sh -c 'mkdir -m 700 ~/.ssh && cat > ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys' < "$OUT/ssh/id.pub"
docker exec "$PROJECT-backup-machine" sh -c 'for k in /etc/ssh/ssh_host_*_key.pub; do echo "backup-machine $(cut -d" " -f1,2 $k)"; done' > "$OUT/ssh/known_hosts"

say "First rollout"
./deploy.sh 1

https() { # host, path, more: prints the status
  local host="$1" path="$2"; shift 2
  curl -s -o /dev/null -w '%{http_code}' --max-time 20 --cacert "$OUT/tls/cert.pem" --resolve "$host.test:8443:127.0.0.1" "https://$host.test:8443$path" "$@" || true
}
expect() { # what, wanted, got
  if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAILED $1: expected $2, got $3"; touch "$OUT/failed"; fi
}
sql() { compose exec -T postgres psql -U postgres -d condoride -Atc "$1"; }

doors() {
  expect "apps reach the API" 200 "$(https api.condoride /v1/app-config)"
  expect "readiness for a check from outside" 200 "$(https api.condoride /actuator/health/readiness)"
  expect "the live channel answers" 400 "$(https api.condoride /ws)"
  local path
  for path in /actuator /actuator/health /actuator/prometheus /admin/v1/auth/login /v1/../admin/v1/auth/login /v1/%2e%2e/admin/v1/auth/login /v3/api-docs /dev/v1/sms-inbox; do
    expect "closed from outside: $path" 404 "$(https api.condoride "$path" --path-as-is)"
  done
  expect "an encoded slash is refused" 400 "$(https api.condoride /v1/..%2fadmin/v1/auth/login --path-as-is)"
  expect "website" 200 "$(https condoride /en)"
  expect "website shows routes from the API" 200 "$(https condoride /en/routes)"
  expect "console asks for a sign-in" 307 "$(https console.condoride /)"
  expect "console's sign-in page" 200 "$(https console.condoride /login)"
  expect "http leads to https" "301 https://api.condoride.test:8443/v1/app-config" \
    "$(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' --resolve api.condoride.test:8880:127.0.0.1 http://api.condoride.test:8880/v1/app-config | sed 's/^308/301/')"
  expect "the API is no superuser of the database" f "$(sql "SELECT rolsuper FROM pg_roles WHERE rolname = 'condoride'")"
}

uploads() {
  local sign=(--aws-sigv4 aws:amz:us-east-1:s3 --user "$(value CONDO_S3_ACCESS_KEY):$(value CONDO_S3_SECRET_KEY)")
  head -c 3000000 /dev/urandom > "$OUT/photo"
  expect "a signed upload" 200 "$(https files.condoride /condoride-private/rehearsal/photo -T "$OUT/photo" "${sign[@]}")"
  expect "a signed download" 200 "$(https files.condoride /condoride-private/rehearsal/photo "${sign[@]}")"
  expect "without a signature: refused" 403 "$(https files.condoride /condoride-private/rehearsal/photo)"
  expect "the storage itself: closed" 404 "$(https files.condoride / "${sign[@]}")"
  expect "deleting from outside: closed" 404 "$(https files.condoride /condoride-private/rehearsal/photo -X DELETE "${sign[@]}")"
}

LINES=( # one of each line in runbooks §2, and the alert it must cause
  "CallForHelp|SOS: call for help 1 on ride 2"
  "HelpTextFailed|Text DESK_SOS of call for help 1 given up: X"
  "NoDatabaseConnection|No database connection within the time allowed"
  "RedisFailed|Not counted for a rate limit: Redis failed (X)"
  "FinanceCheckFailed|Finance check X failed for 1 (repaired 0): 1"
  "ObjectStorageFailed|Object storage failed: X 500"
  "SmsCeiling|Messages by SMS have reached the ceiling of the platform; the rest waits"
  "PushCredentials|The push credentials of the Expo project are wrong: X"
  "AccountNotErased|Account 1 was not erased; it will be tried again"
  "AccountCannotBeErased|Closed account 1 cannot be erased yet: X"
  "UnhandledException|Unhandled exception"
)
alerts() {
  local entry missing seen
  for entry in "${LINES[@]}"; do for _ in 1 2 3 4 5 6 7 8; do echo "{\"@timestamp\":\"$(date -u +%FT%TZ)\",\"log\":{\"level\":\"ERROR\"},\"message\":\"${entry#*|}\"}"; done; done \
    | compose exec -T api-2 sh -c 'cat > /proc/1/fd/1'
  for _ in $(seq 45); do
    seen="$(compose exec -T alertmanager wget -qO- http://127.0.0.1:9093/api/v2/alerts | grep -oE '"alertname":"[A-Za-z]+"' | sort -u || true)"
    missing=""
    for entry in "${LINES[@]}"; do grep -q "\"${entry%%|*}\"" <<< "$seen" || missing+=" ${entry%%|*}"; done
    [ -n "$missing" ] || break
    sleep 2
  done
  expect "every line of runbooks §2 causes its alert" "" "$missing"
  # The numbers are collected every 15 seconds, and an instance that has just started is in them a little later.
  for _ in $(seq 30); do
    seen="$(for q in pg_up redis_up 'count(traefik_service_server_up{service="api@file"}==1)' 'count(up==0) or vector(0)' \
      'count(condoride_outbox_waiting>=0)' 'count(sum(condoride_jobs_seconds_count)>0)'; do
      compose exec -T prometheus promtool query instant http://127.0.0.1:9090 "$q" | sed -n 's/.*=> \([0-9]*\).*/\1/p'; done | xargs)"
    [ "$seen" != "1 1 2 0 2 1" ] || break
    sleep 2
  done
  expect "monitoring sees the database, Redis and both instances, and gets all numbers" "1 1 2 0 2 1" "$seen"
  expect "the numbers of the API are for the monitoring only" 401 "$(compose exec -T api-1 bash -c "exec 3<>/dev/tcp/127.0.0.1/8095 && printf 'GET /actuator/prometheus HTTP/1.0\r\n\r\n' >&3 && head -1 <&3" | cut -d' ' -f2)"
  expect "the alerts on numbers do what they say" SUCCESS "$(docker run --rm --entrypoint promtool -v "$PWD/monitoring:/m:ro" prom/prometheus:v3.17.0 test rules /m/alerts-test.yml 2>&1 | grep -oE "SUCCESS|FAILED" | sort -u)"
  docker run --rm --entrypoint amtool -v "$PWD/monitoring/alertmanager.yml:/a.yml:ro" prom/alertmanager:v0.35.1 check-config /a.yml >/dev/null || expect "alertmanager.yml is valid" yes no
  expect "a call for help reaches the safety desk" safety-desk "$(docker run --rm --entrypoint amtool -v "$PWD/monitoring/alertmanager.yml:/a.yml:ro" prom/alertmanager:v0.35.1 config routes test --config.file=/a.yml severity=sos)"
}

backups() {
  for _ in $(seq 60); do compose logs --no-log-prefix backup | grep -q 'Backup finished' && break; sleep 2; done
  sql "CREATE TABLE public.mark AS SELECT 'before' AS what" >/dev/null
  sleep 1; local moment; moment="$(sql 'SELECT clock_timestamp()')"; sleep 1
  sql "INSERT INTO public.mark VALUES ('after')" >/dev/null
  if ./restore.sh "$moment" > "$OUT/restore.log" 2>&1; then echo "ok   a backup on another machine restores to a chosen moment ($(sed -n 's/== Restored after \(.*\) s.*/\1 s/p' "$OUT/restore.log"))"
  else cat "$OUT/restore.log"; compose logs --tail 20 backup postgres; expect "restore" ok failed; return; fi
  expect "the backup is encrypted" "" "$(docker exec "$PROJECT-backup-machine" sh -c 'grep -rlE "condoride|PostgreSQL" /home/condoride/backup/postgres/backup/condoride/*/backup.manifest || true')"
}

say "Checks"
doors > "$OUT/1" 2>&1 & uploads > "$OUT/2" 2>&1 & alerts > "$OUT/3" 2>&1 & backups > "$OUT/4" 2>&1 & wait
cat "$OUT"/[1-4]
echo "Documents on the backup machine:"
compose restart files-backup >/dev/null 2>&1
for _ in $(seq 20); do [ "$(compose logs --no-log-prefix files-backup | grep -c 'Backup finished')" -ge 2 ] && break; sleep 1; done
expect "documents are copied, with encrypted names" "1 0" "$(docker exec "$PROJECT-backup-machine" sh -c 'cd /home/condoride/backup/files && echo "$(find . -type f -size +2900k | wc -l) $(find . -name "*photo*" | wc -l)"')"

say "Limits count the client, not the proxy, and cannot be tricked"
seq 140 | xargs -P 10 -I{} curl -s -o /dev/null -w '%{http_code}\n' --cacert "$OUT/tls/cert.pem" --resolve api.condoride.test:8443:127.0.0.1 \
  -H 'X-Forwarded-For: 10.9.8.{}' https://api.condoride.test:8443/public/v1/routes | sort | uniq -c > "$OUT/limit"
expect "after 120 a minute, with a false address each time" "120 200 20 429" "$(xargs < "$OUT/limit")"
expect "somebody else still gets in" 200 "$(docker run --rm --network "${PROJECT}_edge" -v "$OUT/tls:/tls:ro" --entrypoint node condo-rehearsal/website:1 -e \
  'process.env.NODE_TLS_REJECT_UNAUTHORIZED="0";fetch("https://api.condoride.test/public/v1/routes").then(r=>console.log(r.status))' 2>/dev/null)"

FLOOD='process.env.NODE_TLS_REJECT_UNAUTHORIZED="0";const n={};await Promise.all(Array.from({length:50},async()=>{for(let i=0;i<30;i++){const r=await fetch("https://api.condoride.test/v1/app-config");await r.arrayBuffer();n[r.status]=(n[r.status]??0)+1}}));console.log(Object.keys(n).join(" "))'
expect "the proxy refuses a flood from one address" "200 429" "$(docker run --rm --network "${PROJECT}_edge" --ip 172.30.83.23 --entrypoint node condo-rehearsal/website:1 --input-type=module -e "$FLOOD" 2>/dev/null)"
expect "while somebody else still gets in" 200 "$(https api.condoride /v1/app-config)"

cat > "$OUT/sign-in.mjs" <<'JS'
// Fills in the console's form as a browser without JavaScript does.
process.env.NODE_TLS_REJECT_UNAUTHORIZED = "0";
const page = `https://${process.env.CONSOLE}/login`;
const html = await (await fetch(page)).text();
const plain = (text) => text.replaceAll("&quot;", '"').replaceAll("&amp;", "&");
const form = new FormData();
for (const [input] of html.matchAll(/<input[^>]*>/g)) {
  const name = input.match(/ name="([^"]*)"/)?.[1];
  if (name) form.set(plain(name), plain(input.match(/ value="([^"]*)"/)?.[1] ?? ""));
}
form.set("email", "nobody@condoride.test");
form.set("password", "not-the-password");
const headers = { Origin: `https://${process.env.CONSOLE}`, ...(process.env.FALSE_ADDRESS && { "X-Forwarded-For": process.env.FALSE_ADDRESS }) };
console.log((await fetch(page, { method: "POST", body: form, headers })).status);
JS
staff() { docker run --rm --network "${PROJECT}_edge" --ip "$1" --add-host console.condoride.test:172.30.83.10 -e CONSOLE=console.condoride.test -e FALSE_ADDRESS="${2:-}" \
  -v "$OUT/sign-in.mjs:/sign-in.mjs:ro" --entrypoint node condo-rehearsal/website:1 /sign-in.mjs 2>/dev/null; }
expect "staff sign in through the console" "200 200 200" "$(echo $(staff 172.30.83.21) $(staff 172.30.83.22) $(staff 172.30.83.22 6.6.6.6))"
expect "two addresses count as two, a false one not at all" 2 "$(compose exec -T redis redis-cli --scan --pattern 'rl:staff:login:ip:*' | grep -c .)"

say "A new version while people use the old one"
( while [ ! -e "$OUT/stop" ]; do https api.condoride /v1/app-config; echo; sleep 0.2; done > "$OUT/during" ) &
( while [ ! -e "$OUT/stop" ]; do compose exec -T admin node -e 'fetch("http://proxy:8090/admin/v1/auth/login",{method:"POST"}).then(r=>console.log(r.status),()=>console.log("none"))'; done > "$OUT/during-console" 2>/dev/null ) &
WATCH=2 ./deploy.sh 2 > "$OUT/deploy.log" 2>&1 || { cat "$OUT/deploy.log"; touch "$OUT/failed"; }
touch "$OUT/stop"; wait
expect "apps: every one of $(wc -l < "$OUT/during" | tr -d ' ') requests was answered" 200 "$(sort -u "$OUT/during" | xargs)"
echo "     console to API during the rollout: $(sort "$OUT/during-console" | uniq -c | xargs)"
expect "both instances run the new version" 2 "$(compose ps --format '{{.Image}}' api-1 api-2 | grep -c ':2$')"

say "Back to the version before, on a schema that is newer"
sql "INSERT INTO flyway_schema_history SELECT max(installed_rank) + 1, '999', 'later', 'SQL', 'V999__later.sql', 1, 'condoride', now(), 1, true FROM flyway_schema_history" >/dev/null
compose run --rm -T migrate > "$OUT/migrate.log" 2>&1 && echo "ok   the old version accepts it" || { tail -5 "$OUT/migrate.log"; touch "$OUT/failed"; }

say "Over to the restored database"
if VOLUME="$(grep -oE 'POSTGRES_VOLUME=[^ ]+' "$OUT/restore.log")"; then
  compose stop api-1 api-2 postgres backup >/dev/null 2>&1
  echo "$VOLUME" >> "$ENV_FILE"
  ./deploy.sh > "$OUT/switch.log" 2>&1 || { cat "$OUT/switch.log"; touch "$OUT/failed"; }
  expect "it holds what was there at the chosen moment, and nothing later" before "$(sql "SELECT string_agg(what, ',') FROM public.mark")"
  expect "the API works on it" 200 "$(https api.condoride /public/v1/routes -H 'X: 1')"
  compose exec -T -u postgres postgres pgbackrest --stanza=condoride check > "$OUT/check.log" 2>&1 && echo "ok   its log goes to the backup machine" || { cat "$OUT/check.log"; touch "$OUT/failed"; }

  say "A second disaster, before the next nightly backup"
  sleep 1; MOMENT="$(sql "SELECT clock_timestamp() AT TIME ZONE 'UTC'")"
  sql "INSERT INTO public.mark VALUES ('second')" >/dev/null
  ./restore.sh "$MOMENT+00" > "$OUT/second.log" 2>&1 && echo "ok   to a moment after the first restore" || { cat "$OUT/second.log"; touch "$OUT/failed"; }
  ./restore.sh > "$OUT/latest.log" 2>&1 || { cat "$OUT/latest.log"; touch "$OUT/failed"; }
  NEWEST="$(sed -n 's/Newest change in it: //p' "$OUT/latest.log")"
  expect "the latest possible holds what came after the first restore" yes "$([[ "$NEWEST" > "$MOMENT" ]] && echo yes || echo "$NEWEST, not after $MOMENT")"
fi

[ ! -e "$OUT/failed" ] || fail "see above"
say "Passed"
