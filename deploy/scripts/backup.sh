#!/usr/bin/env bash
# Dumps the database to backups/. Pictures are on Cloudinary, not on this machine.
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
mkdir -p backups
file="backups/vendora-${1:-$(date +%Y%m%d-%H%M%S)}.dump"
[ ! -e "$file" ] || { echo "$file already exists" >&2; exit 1; }
trap 'rm -f "$file.part"' EXIT
docker compose exec -T postgres pg_dump -U postgres -Fc vendora >"$file.part"
# A dump that cannot be listed cannot be restored.
docker compose exec -T postgres pg_restore --list <"$file.part" >/dev/null
mv "$file.part" "$file"
echo "$file"
