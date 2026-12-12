#!/usr/bin/env bash
# Usage: BACKUP_KEY=PRIVATE_KEY_FILE decrypt-backup.sh FILE.cms OUTPUT   (OUTPUT "-" prints it)
set -euo pipefail
openssl version | grep -q '^OpenSSL [3-9]' ||
  { echo "This needs OpenSSL 3 or newer, not the LibreSSL of macOS: brew install openssl, then a new terminal" >&2; exit 1; }
[ -s "${BACKUP_KEY:-}" ] || { echo "Set BACKUP_KEY to the private key file" >&2; exit 1; }
umask 077
out="${2:?usage: decrypt-backup.sh FILE.cms OUTPUT}"
args=(-decrypt -binary -inform DER -in "$1" -inkey "$BACKUP_KEY")
[ -z "${BACKUP_KEY_PASSPHRASE:-}" ] || args+=(-passin env:BACKUP_KEY_PASSPHRASE)
[ "$out" = - ] || args+=(-out "$out")
# Fails as well when the file was changed: GCM checks every byte.
openssl cms "${args[@]}"
