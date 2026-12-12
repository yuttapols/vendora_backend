#!/usr/bin/env bash
# Regenerates target/openapi.json and copies it to the frontend API client.
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME_25:-$(/usr/libexec/java_home -v 25)}"
./mvnw -B -q ${MVN_OFFLINE:+-o} test -Dtest=OpenApiExportTest -Djacoco.skip=true
TARGET="${OPENAPI_TARGET:-../vendora_frontend/packages/api-client/openapi.json}"
mkdir -p "$(dirname "$TARGET")"
cp target/openapi.json "$TARGET"
echo "openapi.json -> $TARGET"
