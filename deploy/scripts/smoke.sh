#!/usr/bin/env bash
# Checks the running stack from outside. Stops at the first failure. Can be run again and again.
set -euo pipefail
cd "$(dirname "$0")/.."

value() { sed -n "s/^$1=//p" "$2"; }
DOMAIN="$(value BASE_DOMAIN .env)"
PASSWORD="$(value SEED_DEFAULT_PASSWORD .env.api)"
ORIGIN="https://$DOMAIN"
API="$ORIGIN/api/v1"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

ask() { curl -sS --max-time 15 --cacert caddy-root.crt --resolve "$DOMAIN:443:127.0.0.1" --resolve "$DOMAIN:80:127.0.0.1" "$@"; }
get() { ask -f "$@"; }
post() { ask -H 'Content-Type: application/json' -H 'X-Requested-With: vendora' -H "Origin: $ORIGIN" -X POST "$@"; }
code() { ask -o /dev/null -w '%{http_code}' "$@"; }
sql() { docker compose exec -T postgres psql -U postgres -d vendora -tAc "$1"; }
ok() { echo "ok   $1"; }
fail() { echo "FAIL $1" >&2; exit 1; }
contains() { grep -q -- "$2" <<<"$1" || fail "$3"; ok "$3"; }
equals() { [ "$1" = "$2" ] || fail "$3 (expected $2, got $1)"; ok "$3"; }

contains "$(get "$API/public/health")" '"status":"UP"' "API is up behind Caddy"
equals "$(code "http://$DOMAIN/")" 308 "http is redirected to https"

for shop in vendora-coffee:vendora baan-somtam:sunset; do
  body="$(ask "$API/public/shops/${shop%%:*}")"
  contains "$body" "\"preset\":\"${shop##*:}\"" "demo shop ${shop%%:*} has theme ${shop##*:}"
done

login="{\"email\":\"owner.coffee@vendora.local\",\"password\":\"$PASSWORD\"}"
post -f -D "$TMP/login" -c "$TMP/jar" -o /dev/null -d "$login" "$API/auth/login" || fail "owner login"
cookie="$(grep -i '^set-cookie: rt=' "$TMP/login" || true)"
for flag in Secure HttpOnly SameSite=Strict; do contains "$cookie" "$flag" "refresh cookie is $flag"; done
refreshed="$(post -f -b "$TMP/jar" -c "$TMP/jar" -d '{}' "$API/auth/refresh")" || fail "refresh"
contains "$refreshed" '"accessToken"' "refresh with the cookie"

contains "$(get "$ORIGIN/")" '<html' "landing page"
contains "$(get "$ORIGIN/s/vendora-coffee")" 'Vendora Coffee' "shop page shows the shop"
contains "$(get "$ORIGIN/admin/settings/profile")" 'id="root"' "back office, also on a deep link"
equals "$(code "$ORIGIN/admin/assets/gone.js")" 404 "missing back-office asset is a 404"
for page in docs docs/openapi.json swagger-ui/index.html; do
  contains "$(code "$API/$page")" '^40[14]$' "Swagger is closed: /api/v1/$page"
done
equals "$(code "$ORIGIN/actuator/health")" 404 "actuator is not public"

for page in /admin/ /s/vendora-coffee /api/v1/public/health; do
  get -D "$TMP/headers" -o /dev/null "$ORIGIN$page"
  for name in strict-transport-security x-content-type-options x-frame-options referrer-policy content-security-policy; do
    equals "$(grep -ci "^$name:" "$TMP/headers")" 1 "$page sends $name once"
  done
done

# The address a client claims must never be believed: limits and the audit log depend on it.
post -o /dev/null -H 'X-Forwarded-For: 1.2.3.4' \
  -d '{"email":"staff.coffee@vendora.local","password":"wrong-on-purpose"}' "$API/auth/login"
ip="$(sql "SELECT host(ip) FROM audit_logs WHERE action = 'LOGIN_FAILED' ORDER BY id DESC LIMIT 1")"
[ -n "$ip" ] || fail "failed login is in the audit log"
[ "$ip" != 1.2.3.4 ] || fail "forged X-Forwarded-For reached the audit log"
ok "forged X-Forwarded-For is ignored (audit log has $ip)"
post -f -o /dev/null -d "{\"email\":\"staff.coffee@vendora.local\",\"password\":\"$PASSWORD\"}" "$API/auth/login" ||
  fail "staff login"
ok "staff login"

echo "Smoke test passed"
