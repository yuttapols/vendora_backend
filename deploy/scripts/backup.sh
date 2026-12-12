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
# Never sent again as it is: an old dump must not pass for the state of the database now.
[ ! -e "$file" ] || fail "$file already exists. Use another label, for example $label-$stamp"
trap 'rm -f "$file.part" "$file.cms.part"' EXIT
# Left behind when the power failed or the process was killed
find backups -maxdepth 1 -type f -name '*.part' -mtime +0 -delete
used="$(df -Pk backups | awk 'NR == 2 { print $5 + 0 }')"
[ "$used" -lt "${BACKUP_DISK_WARN:-80}" ] || echo "WARNING: the disk is $used% full. PostgreSQL stops when it is full" >&2

docker compose exec -T postgres pg_dump -U postgres -Fc vendora >"$file.part" </dev/null
# Reads every row: the table of contents alone is also fine in a dump that was cut off.
docker compose exec -T postgres pg_restore -f /dev/null <"$file.part"
mv "$file.part" "$file"
daily="vendora-daily-${stamp%-*}.dump"
[ -n "$label" ] || [ -e "backups/$daily" ] || ln "$file" "backups/$daily"
echo "$file"

if [ -z "${BACKUP_REMOTE:-}" ]; then
  echo "NOT sent off this machine: BACKUP_REMOTE is not set in .env.backup" >&2
  exit 0
fi
# rclone takes a name without "r2:" for a new folder on this machine, and an unmounted disk too.
[[ "$BACKUP_REMOTE" =~ ^[A-Za-z0-9_-]+:. ]] || [[ "$BACKUP_REMOTE" = /* && -d "$BACKUP_REMOTE" ]] ||
  fail "NOT sent: BACKUP_REMOTE must be r2:BUCKET/FOLDER or the full path of a folder that exists"
[ -s backup-public.pem ] || fail "backup-public.pem is missing, run scripts/backup-key.sh"
# openssl encrypts a file of any size, but cannot decrypt one over 2 GB and needs 5 times its size in memory.
max="${BACKUP_MAX_MB:-1000}"
[ "$(wc -c <"$file")" -le $((max * 1000000)) ] ||
  fail "NOT sent: $file is larger than $max MB and could not be decrypted again. It is kept here only (README, Backup)"
[ "$(wc -c <"$file")" -le $((max * 700000)) ] ||
  echo "WARNING: the dump is almost too large. Over $max MB it is not sent any more: split it before that (README, Backup)" >&2
openssl cms -encrypt -binary -stream -aes-256-gcm -outform DER -in "$file" -out "$file.cms.part" backup-public.pem

# The defaults of rclone try for more than 10 minutes when the storage does not answer.
rc() { rclone --retries 2 --low-level-retries 3 "$@"; }
digest() { openssl dgst -sha256 -r | cut -d' ' -f1; }
size() { rc lsf --format s "${1%/*}/" --include "${1##*/}" 2>/dev/null || true; }
# Reads the copy back: only what arrived intact counts, and only that is written down in sent.txt.
send() {
  rc copyto --immutable "$file.cms.part" "$BACKUP_REMOTE/$1"
  [ "$(rc cat "$BACKUP_REMOTE/$1" | digest)" = "$(digest <"$file.cms.part")" ] || fail "$1 arrived damaged"
  echo "$BACKUP_REMOTE/$1 $(wc -c <"$file.cms.part" | tr -d ' ')" >>backups/sent.txt
  echo "sent $1"
}
# One copy a day and a week. A damaged one cannot be replaced, so the next gets the time in its name.
send_once() {
  local stem="${1%.dump.cms}" last
  last="$(grep -sF "$BACKUP_REMOTE/$stem" backups/sent.txt | tail -1)" || true
  if [ -n "$last" ] && [ "$(size "${last% *}")" = "${last##* }" ]; then return; fi
  if [ -z "$(size "$BACKUP_REMOTE/$1")" ]; then send "$1"; else send "$stem-${stamp#*-}.dump.cms"; fi
}

if [ -n "$label" ]; then
  send "labelled/$name.cms"
  exit 0
fi
send "regular/$name.cms"
send_once "daily/$daily.cms"
send_once "weekly/vendora-$(date +%G-W%V).dump.cms"

# Old copies offsite are removed by the storage's own rules, so this machine never needs the right to delete.
find backups -maxdepth 1 -type f -name 'vendora-[0-9]*.dump' -mtime +1 -delete
find backups -maxdepth 1 -type f -name 'vendora-daily-*.dump' -mtime +6 -delete
find backups -maxdepth 1 -type f -name 'vendora-pre-deploy-*.dump' -mtime +29 -delete

if [ -z "${BACKUP_PING_URL:-}" ]; then
  echo "WARNING: nobody is told when backups stop. Set BACKUP_PING_URL in .env.backup, in 'quotes'" >&2
else
  curl -fsS -m 10 --retry 3 -o /dev/null "$BACKUP_PING_URL" ||
    echo "Backup is fine, but the monitor did not answer" >&2
fi
