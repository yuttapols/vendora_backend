#!/usr/bin/env bash
# Run on the server: backs up the database, starts version TAG and returns to the version before when it is not healthy.
# The images must be there already (scripts/load-images.sh). .env keeps the old version until the new one is healthy.
# A migration of the database is NOT undone by the return; that needs scripts/restore.sh (PRODUCTION.md).
# Usage: deploy.sh 0.2.0
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
fail() { echo "$1" >&2; exit 1; }
value() { sed -n "s/^$1=//p" "$2"; }
stack() { local version="$1"; shift; VENDORA_TAG="$version" docker compose "$@"; }

tag="${1:-}"
[[ "$tag" =~ ^[0-9A-Za-z][0-9A-Za-z._-]*$ ]] || fail "usage: deploy.sh TAG"
[ -f .env ] && [ -f .env.api ] || fail "Run scripts/init-env.sh prod first"
grep -q '^COMPOSE_FILE=.*docker-compose\.prod\.yml' .env && grep -q '^VENDORA_TAG=' .env ||
  fail ".env is not for production, see .env.prod.example"
for name in JWT_SECRET_CURRENT GUEST_COOKIE_SECRET SMTP_HOST SMTP_USERNAME SMTP_PASSWORD MAIL_FROM; do
  [ -n "$(value "$name" .env.api)" ] || fail "$name is empty in .env.api"
done
[ -n "$(value CLOUDINARY_URL .env.api)" ] || echo "NOTE: CLOUDINARY_URL is empty, uploads will not work" >&2
domain="$(value BASE_DOMAIN .env)"
previous="$(value VENDORA_TAG .env)"
stack "$tag" config -q

server="$(docker version -f '{{.Server.Arch}}')"
for image in api storefront backoffice; do
  arch="$(docker image inspect -f '{{.Architecture}}' "vendora-$image:$tag")" || fail "Run scripts/load-images.sh first"
  [ "$arch" = "$server" ] || fail "vendora-$image:$tag is for $arch, this server is $server"
done
built="$(docker image inspect -f '{{index .Config.Labels "vendora.base-domain"}}' "vendora-storefront:$tag")"
[ "$built" = "$domain" ] || fail "The storefront was built for '$built', but BASE_DOMAIN is '$domain'"
for image in api storefront backoffice; do
  [ -z "$previous" ] || docker image inspect "vendora-$image:$previous" >/dev/null 2>&1 ||
    echo "NOTE: vendora-$image:$previous is gone, so there is no way back if $tag fails" >&2
done

project="$(stack "$tag" config --format json | sed -n 's/^  "name": "\(.*\)",$/\1/p')"
[ -n "$project" ] || fail "The name of the compose project was not found"
volume="$(docker volume ls -q --filter "label=com.docker.compose.project=$project" --filter label=com.docker.compose.volume=pgdata)"
checked="$(stack "$tag" run --rm --no-deps -T caddy caddy validate --config /etc/caddy/Caddyfile 2>&1 </dev/null)" ||
  fail "Nothing was changed. Caddy could not check the Caddyfile:
$(tail -5 <<<"$checked")"

dump=""
if [ -n "$previous$volume" ]; then
  stack "${previous:-$tag}" up -d --no-recreate --wait postgres
  label="pre-deploy-$tag-$(date +%Y%m%d-%H%M%S)"
  scripts/backup.sh "$label" || fail "The backup failed. Nothing was changed"
  dump="backups/vendora-$label.dump"
else
  echo "First start: there is no database to back up"
fi

page() { curl -fsSk --max-time 10 --resolve "$domain:$port:127.0.0.1" "https://$domain:$port$1"; }
answers() { # the way a visitor comes in: through Caddy
  port="$(stack "$1" port caddy 443)" && port="${port##*:}" || return 1
  local try code
  for try in $(seq 20); do
    code=0
    page / >/dev/null 2>&1 || code=$?
    if [ "$code" = 0 ] && page /api/v1/public/health 2>/dev/null | grep '"status":"UP"' >/dev/null &&
      page /admin/ 2>/dev/null | grep 'id="root"' >/dev/null; then return 0; fi
    sleep 3
  done
  # 35: Caddy has no certificate and ends the connection. Another version would not help, and the containers are healthy.
  [ "$code" != 35 ] || return 0
  echo "Version $1 does not answer on https://$domain" >&2
  return 1
}
start() {
  stack "$1" up -d --wait --wait-timeout 360 || return 1
  # Caddy keeps the Caddyfile it started with.
  stack "$1" exec -T caddy cat /etc/caddy/Caddyfile </dev/null | cmp -s - Caddyfile ||
    stack "$1" up -d --wait --no-deps --force-recreate caddy || return 1
  answers "$1"
}

if start "$tag"; then
  sed "s/^VENDORA_TAG=.*/VENDORA_TAG=$tag/" .env >.env.part
  mv .env.part .env
  if ! curl -sS --max-time 10 -o /dev/null --resolve "$domain:$port:127.0.0.1" "https://$domain:$port/"; then
    echo "WARNING: there is no trusted certificate for $domain, so nobody can open it yet. Does the DNS point to this server?" >&2
    echo "Caddy keeps trying by itself. Its last lines:" >&2
    docker compose logs --no-log-prefix --tail 5 caddy >&2 || true
  fi
  echo "Version $tag is running${previous:+ (before: $previous)}"
  [ -z "$previous" ] || [ "$previous" = "$tag" ] ||
    echo "To go back later: scripts/deploy.sh $previous, or when $previous cannot read the new database:
  scripts/restore.sh $dump $previous"
  grep -qs '^BACKUP_REMOTE=.*[A-Za-z0-9]' .env.backup ||
    echo "WARNING: backups are only on this server. Set BACKUP_REMOTE in .env.backup (README, Backup)" >&2
  exit 0
fi

echo "Version $tag is not healthy. Last lines of the API:" >&2
stack "$tag" logs --no-log-prefix --tail 30 api >&2 || true
if [ -z "$previous" ] || [ "$previous" = "$tag" ]; then
  fail "There is no other version to return to. Fix the cause and run deploy.sh again"
fi
echo "Returning to $previous" >&2
if start "$previous"; then
  echo "Version $previous is running again" >&2
else
  echo "VERSION $previous IS NOT HEALTHY EITHER" >&2
fi
fail "Migrations of $tag stay in the database. If $previous has trouble with them: scripts/restore.sh $dump $previous
(what was saved after this backup is then only in a kept database, see PRODUCTION.md)"
