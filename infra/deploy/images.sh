#!/usr/bin/env bash
# Builds the images of the committed version: api, admin, website, postgres. Usage: images.sh [push|save]
#   push  to the registry in IMAGE_PREFIX      save  to condoride-<version>.tar.gz, for `docker load` on the server
# The website has its addresses built in, so this needs WEBSITE_HOST and API_HOST: from .env, or from another file with
# ENV_FILE=. PLATFORM=linux/arm64 for a machine that is not Intel or AMD.
set -euo pipefail
cd "$(dirname "$0")"
FILE="${ENV_FILE:-.env}" ROOT=../..
value() { sed -n "s/^$1=//p" "$FILE" | tail -1; }
PREFIX="${IMAGE_PREFIX:-$(value IMAGE_PREFIX)}"
VERSION="${VERSION:-$(git rev-parse --short=12 HEAD)}"
WEBSITE="$(value WEBSITE_HOST)" API="$(value API_HOST)" SUFFIX="$(value PUBLIC_PORT_SUFFIX)"
: "${PREFIX:?IMAGE_PREFIX is empty}" "${WEBSITE:?WEBSITE_HOST is empty}" "${API:?API_HOST is empty}"
if [ -z "${ALLOW_CHANGES:-}" ] && [ -n "$(git status --porcelain -- $ROOT/condo-backend-api $ROOT/condo-admin $ROOT/condo-website postgres)" ]; then
  echo "There are changes that are not committed; nobody could say later what runs. Commit first." >&2; exit 1
fi

build() { # name, tag, folder, more arguments
  local name="$1" tag="$2" folder="$3"; shift 3
  echo "== $PREFIX/$name:$tag"
  docker build -q --platform "${PLATFORM:-linux/amd64}" -t "$PREFIX/$name:$tag" "$@" "$folder"
}
build api "$VERSION" $ROOT/condo-backend-api
build admin "$VERSION" $ROOT/condo-admin --build-arg NEXT_PUBLIC_MAP_STYLE_URL="$(value CONSOLE_MAP_STYLE_URL)"
build website "$VERSION" $ROOT/condo-website \
  --build-arg NEXT_PUBLIC_SITE_URL="https://$WEBSITE$SUFFIX" --build-arg NEXT_PUBLIC_API_URL="https://$API$SUFFIX" \
  --build-arg NEXT_PUBLIC_APP_STORE_URL="$(value APP_STORE_URL)" --build-arg NEXT_PUBLIC_PLAY_STORE_URL="$(value PLAY_STORE_URL)" \
  --build-arg NEXT_PUBLIC_CONTACT_EMAIL="$(value CONTACT_EMAIL)" --build-arg NEXT_PUBLIC_CONTACT_PHONE="$(value CONTACT_PHONE)"
build postgres 18-1 postgres
ALL=("$PREFIX/api:$VERSION" "$PREFIX/admin:$VERSION" "$PREFIX/website:$VERSION" "$PREFIX/postgres:18-1")

case "${1:-}" in
  push) for image in "${ALL[@]}"; do docker push -q "$image"; done ;;
  save) docker save "${ALL[@]}" | gzip > "condoride-$VERSION.tar.gz"; echo "condoride-$VERSION.tar.gz" ;;
esac
echo "Version $VERSION. On the server: ./deploy.sh $VERSION"
