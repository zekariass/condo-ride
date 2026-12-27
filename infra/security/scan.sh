#!/usr/bin/env bash
# Security scans, the same here and on GitHub (.github/workflows/security.yml). Needs Docker.
#   infra/security/scan.sh dependencies   known vulnerabilities in the Java and npm packages (JDK 25 for the Java list)
#   infra/security/scan.sh code           weaknesses in our own code (Semgrep)
#   infra/security/scan.sh secrets        keys and passwords in the whole Git history (Gitleaks)
#   infra/security/scan.sh                all of them
# The code stays on this machine. Package names and versions go to api.osv.dev; Semgrep loads its rules from semgrep.dev.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"

OSV="ghcr.io/google/osv-scanner@sha256:d643fe87a1690564aad3675d994a2b602b03ac8284f54ee832b2222d0c0c2612" # 2.8.1
SEMGREP="semgrep/semgrep@sha256:2408c330d17e5454690bb878ecbe48161ca20dca131c763128f0dc4b01e27d40" # 1.189.0
GITLEAKS="ghcr.io/gitleaks/gitleaks@sha256:c00b6bd0aeb3071cbcb79009cb16a60dd9e0a7c60e2be9ab65d25e6bc8abbb7f" # 8.30.1

dependencies() {
  # Maven has no lock file, so Maven itself says what goes into the API.
  (cd "$ROOT/condo-backend-api" && ./mvnw -B -q org.cyclonedx:cyclonedx-maven-plugin:makeAggregateBom -DincludeTestScope=false)
  docker run --rm -v "$ROOT:/repo:ro" "$OSV" scan source --config /repo/infra/security/osv-scanner.toml \
    -L /repo/condo-backend-api/target/bom.json \
    -L /repo/condo-mobile/package-lock.json \
    -L /repo/condo-admin/package-lock.json \
    -L /repo/condo-website/package-lock.json
}

code() {
  docker run --rm -v "$ROOT:/src:ro" -w /src "$SEMGREP" semgrep scan --metrics=off --error --quiet \
    --config p/java --config p/typescript --config p/react --config p/nextjs --config p/owasp-top-ten --config p/github-actions \
    --exclude node_modules --exclude .next --exclude target --exclude condo-backend-api/src/main/jooq
}

secrets() {
  docker run --rm -v "$ROOT:/repo:ro" "$GITLEAKS" git /repo --config /repo/infra/security/gitleaks.toml --redact --no-banner
}

case "${1:-all}" in
  dependencies | code | secrets) "$1" ;;
  all)
    failed=0
    for scan in secrets code dependencies; do
      echo "== $scan"
      "$0" "$scan" || failed=1
    done
    exit $failed
    ;;
  *)
    echo "usage: $0 [dependencies|code|secrets]" >&2
    exit 2
    ;;
esac
