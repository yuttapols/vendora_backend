#!/usr/bin/env bash
# Removes this stack with ALL its data (database, certificates, logs). Other projects are not touched.
set -euo pipefail
cd "$(dirname "$0")/.."
read -r -p "Delete all data of the '$(docker compose config --format json | sed -n 's/^  "name": "\(.*\)",$/\1/p')' stack? Type yes: " answer
[ "$answer" = yes ] || { echo "Nothing deleted"; exit 1; }
docker compose down -v
