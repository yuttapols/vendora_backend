#!/usr/bin/env bash
# Replaces the database with a dump from backup.sh. The dump is loaded and checked next to the current database first,
# so a broken or empty file changes nothing. The current database is kept under another name.
# Usage: restore.sh backups/FILE.dump [TAG]               a copy from offsite.sh (.cms) also needs BACKUP_KEY=FILE
#        restore.sh vendora_before_restore_DATE_TIME [TAG]     undo: puts that kept database back
# TAG (production): the version that fits this database, when it is not the one that runs. It is started and saved in .env.
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
fail() { echo "$1" >&2; exit 1; }
dump="${1:?usage: scripts/restore.sh backups/<file>.dump [TAG]}"
running="$(sed -n 's/^VENDORA_TAG=//p' .env 2>/dev/null || true)"
tag="${2:-$running}"
[ -z "${2:-}" ] || { [[ "$2" =~ ^[0-9A-Za-z][0-9A-Za-z._-]*$ ]] && grep -qs '^VENDORA_TAG=' .env; } ||
  fail "A version can only be given in production, like 0.2.0"
[ -z "$tag" ] || export VENDORA_TAG="$tag"
kept="vendora_before_restore_$(date +%Y%m%d_%H%M%S)"
new=vendora_restoring
if [[ "$dump" =~ ^vendora_before_restore_[0-9_]+$ ]]; then new="$dump"; else [ -s "$dump" ] || fail "$dump not found"; fi
# Found out now, and not when the API is already stopped.
for image in $(docker compose config --images); do
  docker image inspect "$image" >/dev/null 2>&1 || fail "$image is not on this machine. Nothing changed"
done

psql() { docker compose exec -T postgres psql -q -v ON_ERROR_STOP=1 -U postgres -d "$@" </dev/null; }
databases() {
  psql postgres -c "SELECT datname AS database, pg_size_pretty(pg_database_size(datname)) AS size FROM pg_database
    WHERE datname = 'vendora' OR datname LIKE 'vendora_before_restore_%' ORDER BY 1"
}
databases
echo "Every restore keeps one more of these; free disk: $(docker compose exec -T postgres df -Ph /var/lib/postgresql/data </dev/null | awk 'NR == 2 { print $4 }')"
read -r -p "Replace the current database with $dump${2:+ and run version $2}? Type yes: " answer
[ "$answer" = yes ] || { echo "Nothing changed"; exit 1; }

step=loading
tmp="$(mktemp -d)"
finish() {
  rm -rf "$tmp"
  case "$step" in loading | stopped)
    psql postgres -c 'DROP DATABASE IF EXISTS vendora_restoring WITH (FORCE)' 2>/dev/null || true ;;
  esac
  case "$step" in
    stopped) echo "THE API IS STOPPED. Start it again: docker compose up -d" >&2 ;;
    starting) echo "THE DATABASE IS REPLACED, but not everything runs: see docker compose ps, then docker compose up -d" >&2 ;;
  esac
}
trap finish EXIT
trap 'exit 130' INT TERM HUP
if [ "$new" != "$dump" ]; then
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
if [ -n "$current" ]; then
  rename vendora "$kept"
  # Said before it happens, so it is also known when this breaks off.
  echo "The database from before is kept as $kept"
  echo "  put it back:  scripts/restore.sh $kept${running:+ $running}"
  echo "  delete it:    docker compose exec postgres dropdb -U postgres $kept"
fi
rename "$new" vendora
step=stopped
docker compose stop api
psql postgres -o /dev/null --single-transaction "${swap[@]}" ||
  { docker compose start api && step=loading; fail "Nothing changed, try again"; }
step=starting
if [ -n "${2:-}" ]; then
  sed "s/^VENDORA_TAG=.*/VENDORA_TAG=$2/" .env >.env.part
  mv .env.part .env
fi

# Redis still holds cached ids and token versions of the database that was replaced.
flush='REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli FLUSHALL'
docker compose exec -T redis sh -c "$flush" >/dev/null </dev/null ||
  fail "Redis still has old data. First run: docker compose up -d --wait redis && docker compose exec redis sh -c '$flush'"
docker compose up -d --wait --wait-timeout 360
step=done
databases
echo "Restored $1${2:+, version $2 is running}"
