#!/usr/bin/env bash
# Replaces the database with a dump from backup.sh. The dump is loaded and checked next to the current database first,
# so a broken or empty file changes nothing. The current database is kept under another name.
# Usage: restore.sh backups/FILE.dump                     a copy from offsite.sh (.cms) also needs BACKUP_KEY=FILE
#        restore.sh vendora_before_restore_DATE_TIME      undo: puts that kept database back
set -euo pipefail
cd "$(dirname "$0")/.."
fail() { echo "$1" >&2; exit 1; }
dump="${1:?usage: scripts/restore.sh backups/<file>.dump}"
kept="vendora_before_restore_$(date +%Y%m%d_%H%M%S)"
new=vendora_restoring
if [[ "$dump" =~ ^vendora_before_restore_[0-9_]+$ ]]; then new="$dump"; else [ -s "$dump" ] || fail "$dump not found"; fi
read -r -p "Replace the current database with $dump? Type yes: " answer
[ "$answer" = yes ] || { echo "Nothing changed"; exit 1; }

psql() { docker compose exec -T postgres psql -q -v ON_ERROR_STOP=1 -U postgres -d "$@" </dev/null; }
if [ "$new" != "$dump" ]; then
  tmp="$(mktemp -d)"
  trap 'rm -rf "$tmp"' EXIT
  case "$dump" in *.cms) scripts/decrypt-backup.sh "$dump" "$tmp/dump"; dump="$tmp/dump" ;; esac
  psql postgres -c 'DROP DATABASE IF EXISTS vendora_restoring WITH (FORCE)' \
    -c 'CREATE DATABASE vendora_restoring OWNER vendora_owner' \
    -c 'GRANT CONNECT ON DATABASE vendora_restoring TO vendora_app'
  docker compose exec -T postgres pg_restore -U postgres -d vendora_restoring --exit-on-error <"$dump"
fi
[ "$(psql "$new" -tAc 'SELECT count(*) > 0 AND bool_and(success) FROM flyway_schema_history')" = t ] ||
  fail "$1 is not a complete Vendora database. Nothing changed"

# Both names change together or not at all. After an earlier accident there may be no `vendora` to keep.
# RENAME waits for the sessions that were just ended and lets no new one in.
swap=()
rename() {
  swap+=(-c "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '$1'" -c "ALTER DATABASE $1 RENAME TO $2")
}
current="$(psql postgres -tAc "SELECT 1 FROM pg_database WHERE datname = 'vendora'")"
[ -z "$current" ] || rename vendora "$kept"
rename "$new" vendora
docker compose stop api
psql postgres -o /dev/null --single-transaction "${swap[@]}" || { docker compose start api; fail "Nothing changed, try again"; }

# Redis still holds cached ids and token versions of the database that was replaced.
docker compose exec -T redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli FLUSHALL' >/dev/null </dev/null
healthy=yes
docker compose up -d --wait --wait-timeout 180 || healthy=
if [ -n "$current" ]; then
  echo "The database from before is kept as $kept"
  echo "  put it back:  scripts/restore.sh $kept"
  echo "  delete it:    docker compose exec postgres dropdb -U postgres $kept"
fi
[ -n "$healthy" ] || fail "Restored $1, but the stack is not healthy"
echo "Restored $1"
