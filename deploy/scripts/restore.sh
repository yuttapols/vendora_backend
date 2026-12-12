#!/usr/bin/env bash
# Replaces the database with a dump from backup.sh. The dump is loaded next to the current database first,
# so a broken file changes nothing. A copy from offsite.sh (.cms) needs BACKUP_KEY=PRIVATE_KEY_FILE.
set -euo pipefail
cd "$(dirname "$0")/.."
dump="${1:?usage: scripts/restore.sh backups/<file>.dump}"
[ -s "$dump" ] || { echo "$dump not found" >&2; exit 1; }
read -r -p "Replace the current database with $dump? Type yes: " answer
[ "$answer" = yes ] || { echo "Nothing changed"; exit 1; }

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
case "$dump" in *.cms) scripts/decrypt-backup.sh "$dump" "$tmp/dump"; dump="$tmp/dump" ;; esac

psql() { docker compose exec -T postgres psql -q -v ON_ERROR_STOP=1 -U postgres -d "$@"; }
psql postgres -c 'DROP DATABASE IF EXISTS vendora_restoring WITH (FORCE)' \
  -c 'CREATE DATABASE vendora_restoring OWNER vendora_owner' \
  -c 'GRANT CONNECT ON DATABASE vendora_restoring TO vendora_app'
docker compose exec -T postgres pg_restore -U postgres -d vendora_restoring --exit-on-error <"$dump"

docker compose stop api
psql postgres -c 'DROP DATABASE vendora WITH (FORCE)' -c 'ALTER DATABASE vendora_restoring RENAME TO vendora'
# Redis still holds cached ids and token versions of the database that is gone.
docker compose exec -T redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli FLUSHALL' >/dev/null
docker compose up -d --wait --wait-timeout 180
echo "Restored $1"
