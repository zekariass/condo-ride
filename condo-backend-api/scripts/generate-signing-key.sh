#!/usr/bin/env bash
# Prints a new private EC P-256 JWK for signing access tokens (CONDO_JWT_SIGNING_JWK).
# Store it in the environment's secret manager; never commit it. Usage: scripts/generate-signing-key.sh [kid]
set -euo pipefail
cd "$(dirname "$0")/.."
KID="${1:-$(date -u +%Y%m%d)}"
CP="$(./mvnw -q -B dependency:build-classpath -Dmdep.outputFile=/dev/stdout -Dmdep.includeArtifactIds=nimbus-jose-jwt)"
printf '%s\n' \
  "import com.nimbusds.jose.jwk.*; import com.nimbusds.jose.jwk.gen.*;" \
  "System.out.println(new ECKeyGenerator(Curve.P_256).keyUse(KeyUse.SIGNATURE).keyID(\"$KID\").generate().toJSONString());" \
  "/exit" | jshell --class-path "$CP" -q -s 2>/dev/null | grep '^{'
