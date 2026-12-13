#!/usr/bin/env bash
# This machine only: builds the images, starts the stack and waits until everything is healthy.
set -euo pipefail
cd "$(dirname "$0")/.."
! grep -qs '^COMPOSE_FILE=.*prod' .env || { echo "This is production, use scripts/deploy.sh" >&2; exit 1; }
[ -f .env ] && [ -f .env.api ] || ./scripts/init-env.sh
docker compose build
docker compose up -d --wait --wait-timeout 180
# git replaces the Caddyfile instead of writing into it, and a running container keeps the old one.
docker compose up -d --no-deps --force-recreate --wait --wait-timeout 60 caddy
# The public half of Caddy's local CA, for curl and the E2E tests.
docker compose cp caddy:/data/caddy/pki/authorities/local/root.crt ./caddy-root.crt >/dev/null
docker compose ps
domain="$(sed -n 's/^BASE_DOMAIN=//p' .env)"
echo "Landing https://$domain · back office https://$domain/admin · mail http://127.0.0.1:$(sed -n 's/^MAILPIT_PORT=//p' .env)"
