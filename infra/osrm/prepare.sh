#!/usr/bin/env bash
# Downloads the OpenStreetMap Ethiopia extract and preprocesses it for OSRM (car profile, MLD).
# Run once, and again monthly to refresh map data (technical design §19).
#
#   ./infra/osrm/prepare.sh            # skips the download if the extract is already present
#   ./infra/osrm/prepare.sh --refresh  # downloads a fresh extract
set -euo pipefail

cd "$(dirname "$0")"
DATA_DIR="$(pwd)/data"
IMAGE="ghcr.io/project-osrm/osrm-backend:v26.11.0-debian"
EXTRACT_URL="https://download.geofabrik.de/africa/ethiopia-latest.osm.pbf"
PBF="ethiopia-latest.osm.pbf"

mkdir -p "$DATA_DIR"

if [[ "${1:-}" == "--refresh" || ! -f "$DATA_DIR/$PBF" ]]; then
  echo "Downloading $EXTRACT_URL ..."
  curl -fL --retry 3 -o "$DATA_DIR/$PBF.part" "$EXTRACT_URL"
  mv "$DATA_DIR/$PBF.part" "$DATA_DIR/$PBF"
fi

run() { docker run --rm -v "$DATA_DIR:/data" "$IMAGE" "$@"; }

echo "osrm-extract (car profile) ..."
run osrm-extract -p /opt/car.lua "/data/$PBF"
echo "osrm-partition ..."
run osrm-partition /data/ethiopia-latest.osrm
echo "osrm-customize ..."
run osrm-customize /data/ethiopia-latest.osrm

echo "Done. Start the engine with:"
echo "  docker compose -f infra/docker-compose.yml --profile routing up -d osrm"
