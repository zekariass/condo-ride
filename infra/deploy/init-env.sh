#!/usr/bin/env bash
# Makes .env with new secrets, once for each environment. Usage: init-env.sh <staging|prod> <domain>
# Afterwards fill in what is empty (README). It never overwrites an existing file.
set -euo pipefail
cd "$(dirname "$0")"
PROFILE="${1:-}" DOMAIN="${2:-}" FILE="${ENV_FILE:-.env}"
[[ "$PROFILE" =~ ^(staging|prod)$ && -n "$DOMAIN" ]] || { sed -n 2,3p "$0"; exit 1; }
[ ! -e "$FILE" ] || { echo "$FILE exists. Its keys cannot be made again (runbooks §5): not touched." >&2; exit 1; }

b64url() { base64 | tr -d '\n=' | tr '/+' '_-'; }
key32() { openssl rand -base64 32; }
word() { openssl rand -hex 24; }
# The private key as openssl writes it: 7 bytes, 32 of the number d, 14, then the point: 04, x, y.
DER="$(mktemp)"; trap 'rm -f "$DER"' EXIT
openssl ecparam -name prime256v1 -genkey -noout -outform DER > "$DER"
part() { tail -c +"$1" "$DER" | head -c 32 | b64url; }
JWK="{\"kty\":\"EC\",\"crv\":\"P-256\",\"use\":\"sig\",\"kid\":\"$(date -u +%Y%m%d)\",\"d\":\"$(part 8)\",\"x\":\"$(part 58)\",\"y\":\"$(part 90)\"}"

umask 077
cat > "$FILE" <<END
# Settings and secrets of this server. Never commit it, never send it. K = keep a sealed copy outside the data centre.
CONDO_PROFILE=$PROFILE
IMAGE_PREFIX=condoride
CONDO_VERSION=

# --- Addresses: all four lead to this server (DNS A records) ---
WEBSITE_HOST=$DOMAIN
API_HOST=api.$DOMAIN
CONSOLE_HOST=console.$DOMAIN
FILES_HOST=files.$DOMAIN
# letsencrypt, or files: secrets/tls/cert.pem and key.pem
TLS=letsencrypt
ACME_EMAIL=

# --- On the website, the store addresses also for updates of the app; empty: not shown ---
APP_STORE_URL=
PLAY_STORE_URL=
CONTACT_EMAIL=
CONTACT_PHONE=

# --- Map of the console; empty: the public OpenStreetMap tiles, which are for tests only (D-23) ---
CONSOLE_MAP_STYLE_URL=

# --- First platform admin, made while there are no staff. Empty the three after the first sign-in ---
CONDO_BOOTSTRAP_ADMIN_EMAIL=
CONDO_BOOTSTRAP_ADMIN_PASSWORD=
CONDO_BOOTSTRAP_ADMIN_FULL_NAME=

# --- Messages: none until the providers are chosen (D-24). Without SMS nobody can sign in to the app ---
CONDO_SMS_PROVIDER=none
CONDO_PUSH_PROVIDER=none
CONDO_EXPO_ACCESS_TOKEN=
CONDO_SAFETY_DESK_PHONES=

# --- The backup machine; its key in secrets/backup ---
BACKUP_SFTP_HOST=
BACKUP_SFTP_PORT=22
BACKUP_SFTP_USER=
BACKUP_PATH=/condoride
# K
BACKUP_PASSPHRASE=$(word)

# --- Memory, for a server with 16 GB ---
PG_SHARED_BUFFERS=2GB
PG_CACHE=6GB
API_MEMORY=2g

# --- Secrets (runbooks §5) ---
POSTGRES_PASSWORD=$(word)
CONDO_DB_PASSWORD=$(word)
CONDO_S3_ACCESS_KEY=condoride
CONDO_S3_SECRET_KEY=$(word)
CONDO_JWT_SIGNING_JWK='$JWK'
# K
CONDO_DATA_ENCRYPTION_KEY=$(key32)
CONDO_OTP_PEPPER=$(word)
CONDO_BOARDING_SIGNING_KEY=$(key32)
CONDO_METRICS_TOKEN=$(word)
GRAFANA_PASSWORD=$(word)
END
mkdir -p secrets/{tls,backup,alerts}
echo "Made $FILE. Fill in what is empty: README.md, step 3."
