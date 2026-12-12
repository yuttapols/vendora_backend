#!/usr/bin/env bash
# Creates .env and .env.api with random secrets. An existing file is never changed.
# Usage: init-env.sh         this machine
#        init-env.sh prod    the production server
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
case "${1:-}" in
  "") kind="" ;;
  prod) kind=".prod" ;;
  *) echo "usage: init-env.sh [prod]" >&2; exit 1 ;;
esac

fill() { # file, example, then NAME=value pairs
  local file="$1" example="$2" pair content
  shift 2
  if [ -e "$file" ]; then
    echo "$file exists, kept"
    return
  fi
  content="$(cat "$example")"
  for pair in "$@"; do
    content="$(printf '%s\n' "$content" | awk -v n="${pair%%=*}" -v v="${pair#*=}" '$0 == n"=" { print n"="v; next } { print }')"
  done
  printf '%s\n' "$content" >"$file"
  echo "$file created"
}

fill .env ".env$kind.example" \
  "POSTGRES_PASSWORD=$(openssl rand -hex 24)" \
  "VENDORA_OWNER_PASSWORD=$(openssl rand -hex 24)" \
  "VENDORA_APP_PASSWORD=$(openssl rand -hex 24)" \
  "REDIS_PASSWORD=$(openssl rand -hex 24)"
fill .env.api ".env.api$kind.example" \
  "JWT_SECRET_CURRENT=$(openssl rand -base64 48)" \
  "GUEST_COOKIE_SECRET=$(openssl rand -base64 48)" \
  "SEED_DEFAULT_PASSWORD=Demo$(openssl rand -hex 5)"
if [ -n "$kind" ]; then
  echo "Now fill in BASE_DOMAIN and ACME_EMAIL in deploy/.env, SMTP_*, MAIL_FROM and CLOUDINARY_URL in deploy/.env.api"
  exit 0
fi
echo "Password of the demo accounts: SEED_DEFAULT_PASSWORD in deploy/.env.api"
