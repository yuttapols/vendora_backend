#!/usr/bin/env bash
# Creates the key pair for offsite backups. Run it on your own computer, never on the server.
# Usage: backup-key.sh PRIVATE_KEY_FILE
set -euo pipefail
openssl version | grep -q '^OpenSSL [3-9]' ||
  { echo "This needs OpenSSL 3 or newer, not the LibreSSL of macOS: brew install openssl, then a new terminal" >&2; exit 1; }
key="${1:?usage: scripts/backup-key.sh ~/vendora-backup.key}"
mkdir -p "$(dirname "$key")"
key="$(cd "$(dirname "$key")" && pwd -P)/$(basename "$key")"
cd "$(dirname "$0")/.."
umask 077
case "$key" in "$(cd .. && pwd -P)"/*) echo "Keep the private key outside this project" >&2; exit 1 ;; esac
[ ! -e "$key" ] && [ ! -e backup-public.pem ] || { echo "A key already exists, nothing changed" >&2; exit 1; }

pass=()
[ -z "${BACKUP_KEY_PASSPHRASE:-}" ] || pass=(-passout env:BACKUP_KEY_PASSPHRASE)
trap 'rm -f "$key.part" backup-public.pem.part "$key.probe"' EXIT
openssl req -x509 -newkey rsa:4096 -sha256 -days 36500 -subj /CN=vendora-backup \
  -keyout "$key.part" -out backup-public.pem.part ${pass[@]+"${pass[@]}"}
echo probe | openssl cms -encrypt -binary -aes-256-gcm -outform DER -out "$key.probe" backup-public.pem.part
BACKUP_KEY="$key.part" scripts/decrypt-backup.sh "$key.probe" - | grep -qx probe
mv "$key.part" "$key"
mv backup-public.pem.part backup-public.pem
echo "Private key: $key  (keep two copies and the passphrase; without them no offsite backup can be opened)"
echo "Public key:  deploy/backup-public.pem  (copy it to the server)"
