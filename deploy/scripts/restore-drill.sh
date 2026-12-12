#!/usr/bin/env bash
# Proves that a backup can be restored: loads it into a throwaway database and counts the rows.
# Usage: restore-drill.sh FILE.dump | BACKUP_KEY=PRIVATE_KEY_FILE restore-drill.sh FILE.dump.cms
set -euo pipefail
dump="${1:?usage: scripts/restore-drill.sh FILE}"
[ -s "$dump" ] || { echo "$dump not found" >&2; exit 1; }
root="$(cd "$(dirname "$0")/../.." && pwd)"
box="vendora-restore-drill-test-$$"
tmp="$(mktemp -d)"
trap 'docker rm -fv "$box" >/dev/null 2>&1 || true; rm -rf "$tmp"' EXIT
case "$dump" in *.cms) "$root/deploy/scripts/decrypt-backup.sh" "$dump" "$tmp/dump"; dump="$tmp/dump" ;; esac

start=$SECONDS
docker run -d --name "$box" --network none -e POSTGRES_DB=vendora -e POSTGRES_PASSWORD=drill \
  -e VENDORA_OWNER_PASSWORD=drill -e VENDORA_APP_PASSWORD=drill \
  -v "$root/docker/postgres-init:/docker-entrypoint-initdb.d:ro" postgres:17-alpine >/dev/null
for _ in $(seq 60); do
  docker exec "$box" pg_isready -q -h 127.0.0.1 -U postgres -d vendora && break
  sleep 1
done
docker exec -i "$box" pg_restore -U postgres -d vendora --exit-on-error <"$dump"

sql() { docker exec "$box" psql -v ON_ERROR_STOP=1 -U postgres -d vendora -tAc "$1" </dev/null; }
[ "$(sql 'SELECT count(*) > 0 AND bool_and(success) FROM flyway_schema_history')" = t ] ||
  { echo "The migrations in this backup are not complete" >&2; exit 1; }
for table in companies users customers bills payments; do
  if [ -n "$(sql "SELECT to_regclass('$table')")" ]; then printf '%-10s %s\n' "$table" "$(sql "SELECT count(*) FROM $table")"; fi
done
echo "Restore drill passed in $((SECONDS - start))s: $1"
