#!/usr/bin/env bash
# Usage: offsite.sh list | offsite.sh get daily/vendora-daily-20261212.dump.cms
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
set -a; . ./.env.backup; set +a
: "${BACKUP_REMOTE:?is not set in .env.backup}"
case "${1:-}" in
  list) rclone lsf -R --files-only --format tsp --separator '  ' "$BACKUP_REMOTE" | sort ;;
  get)
    file="backups/offsite/$(basename "${2:?which file?}")"
    rclone copyto "$BACKUP_REMOTE/$2" "$file"
    echo "$file"
    ;;
  *) echo "usage: offsite.sh list | get FILE" >&2; exit 1 ;;
esac
