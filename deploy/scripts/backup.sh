#!/usr/bin/env bash
# Dumps the database to backups/ and sends an encrypted copy off this machine (settings in .env.backup).
# Usage: backup.sh          regular run, from cron
#        backup.sh LABEL    extra one, for example pre-deploy-0.2.0
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
[ ! -f .env.backup ] || { set -a; . ./.env.backup; set +a; }
fail() { echo "$1" >&2; exit 1; }

label="${1:-}"
case "$label" in *[!A-Za-z0-9._-]* | [0-9]* | daily-*) fail "Bad label: $label" ;; esac
stamp="$(date +%Y%m%d-%H%M%S)"
name="vendora-${label:-$stamp}.dump"
file="backups/$name"
mkdir -p backups
[ ! -e "$file" ] || fail "$file already exists"
trap 'rm -f "$file.part" "$file.cms.part"' EXIT

docker compose exec -T postgres pg_dump -U postgres -Fc vendora >"$file.part" </dev/null
# A dump that cannot be listed cannot be restored.
docker compose exec -T postgres pg_restore --list <"$file.part" >/dev/null
mv "$file.part" "$file"
daily="vendora-daily-${stamp%-*}.dump"
[ -n "$label" ] || [ -e "backups/$daily" ] || ln "$file" "backups/$daily"
echo "$file"

if [ -z "${BACKUP_REMOTE:-}" ]; then
  echo "NOT sent off this machine: BACKUP_REMOTE is not set in .env.backup" >&2
  exit 0
fi

[ -s backup-public.pem ] || fail "backup-public.pem is missing, run scripts/backup-key.sh"
openssl cms -encrypt -binary -stream -aes-256-gcm -outform DER -in "$file" -out "$file.cms.part" backup-public.pem

digest() { openssl dgst -sha256 -r | cut -d' ' -f1; }
sent() { rclone lsf "$BACKUP_REMOTE/${1%/*}/" --include "${1##*/}" 2>/dev/null | grep -q .; }
# Reads the copy back: only what arrived intact counts.
send() {
  rclone copyto --immutable "$file.cms.part" "$BACKUP_REMOTE/$1"
  [ "$(rclone cat "$BACKUP_REMOTE/$1" | digest)" = "$(digest <"$file.cms.part")" ] || fail "$1 arrived damaged"
  echo "sent $1"
}

if [ -n "$label" ]; then
  send "labelled/$name.cms"
  exit 0
fi
send "regular/$name.cms"
daily="daily/$daily.cms"
weekly="weekly/vendora-$(date +%G-W%V).dump.cms"
sent "$daily" || send "$daily"
sent "$weekly" || send "$weekly"

# Old copies offsite are removed by the storage's own rules, so this machine never needs the right to delete.
find backups -maxdepth 1 -type f -name 'vendora-[0-9]*.dump' -mtime +1 -delete
find backups -maxdepth 1 -type f -name 'vendora-daily-*.dump' -mtime +6 -delete
find backups -maxdepth 1 -type f -name 'vendora-pre-deploy-*.dump' -mtime +29 -delete

[ -z "${BACKUP_PING_URL:-}" ] || curl -fsS -m 10 --retry 3 -o /dev/null "$BACKUP_PING_URL" ||
  echo "Backup is fine, but the monitor did not answer" >&2
