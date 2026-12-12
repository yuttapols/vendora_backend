#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME_25:-$(/usr/libexec/java_home -v 25)}"
MVN="${MVN:-./mvnw}"
if [ ! -x "$MVN" ]; then
  MVN="/Applications/IntelliJ IDEA.app/Contents/plugins/maven-plugin/lib/maven3/bin/mvn"
fi
"$MVN" -B ${MVN_OFFLINE:+-o} spotless:check verify
