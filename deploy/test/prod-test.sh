#!/usr/bin/env bash
# Runs the production files with their memory limits on this machine, as a separate compose project (vendora-prodtest,
# ports 18443 and 18880), and tests deploy.sh: first start, update, failed backup and return to the version before.
# Needs the three vendora-*:0.1.0-local images. Nothing is downloaded and no other project is touched.
# It always removes its own containers, volumes, networks and images (vendora-*:prodtest-*).
# Usage: prod-test.sh
set -euo pipefail
cd "$(dirname "$0")/../.."
T="$(mktemp -d)"
P=vendora-prodtest
export COMPOSE_PROJECT_NAME="$P"
IMAGES="$(for i in api storefront backoffice; do for v in 1 2 3 4 5; do echo "vendora-$i:prodtest-$v"; done; done)"
. deploy/test/cleanup.sh
for port in 18443 18880; do ! nc -z 127.0.0.1 "$port" 2>/dev/null || { echo "Port $port is in use" >&2; exit 1; }; done
mkdir -p "$T/project"
git ls-files -co --exclude-standard deploy docker | tar -cf - -T - | tar -xf - -C "$T/project"
mkdir "$T/image"
cd "$T/project/deploy"

ok() { echo "ok   $1"; }
fail() { echo "FAIL $1" >&2; tail -40 "$T/out" >&2 2>/dev/null || true; exit 1; }
equals() { [ "$1" = "$2" ] || fail "$3 (expected $2, got $1)"; ok "$3"; }
passes() { local name="$1"; shift; "$@" >"$T/out" 2>&1 </dev/null || fail "$name"; ok "$name"; }
refuses() { local name="$1"; shift; if "$@" >"$T/out" 2>&1 </dev/null; then fail "$name"; fi; ok "$name"; }
says() { grep -q -- "$1" "$T/out" || fail "it says: $1"; ok "it says: $1"; }
put() { sed "s|^$1=.*|$1=$2|" "$3" >"$T/new" && cat "$T/new" >"$3"; }
running() { sed -n 's/^VENDORA_TAG=//p' .env; }
image() { docker inspect -f '{{.Config.Image}}' "$P-$1-1"; }
sql() { docker compose exec -T postgres psql -U postgres -d vendora -qtAc "$1" </dev/null; }
ask() { curl -sSk --max-time 15 --resolve vendora.localhost:18443:127.0.0.1 "$@"; }
restore() { echo yes | scripts/restore.sh "$@"; }
API=https://vendora.localhost:18443/api/v1

derive() { # image, version, extra line
  printf 'FROM vendora-%s:0.1.0-local\nLABEL vendora.base-domain=%s\n%s\n' "$1" "${domain:-vendora.localhost}" "${3:-}" |
    docker build -q --pull=false -t "vendora-$1:prodtest-$2" - >/dev/null
}
for i in api storefront backoffice; do derive "$i" 1; derive "$i" 2; done
derive storefront 3; derive backoffice 3
derive api 3 'ENTRYPOINT ["sh", "-c", "echo broken on purpose; exit 1"]'
derive storefront 5; derive backoffice 5
# A version with a migration that the version before cannot read. Its own code does not know the column either.
derive api 5 "ENV SPRING_FLYWAY_LOCATIONS=classpath:db/migration,filesystem:/extra SPRING_JPA_HIBERNATE_DDL_AUTO=none
COPY <<SQL /extra/V900__rename.sql
ALTER TABLE companies RENAME COLUMN tax_id TO tax_number;
SQL"
for i in api storefront backoffice; do domain=vendora.test derive "$i" 4; done

passes "environment files for production" scripts/init-env.sh prod
put COMPOSE_FILE docker-compose.yml:docker-compose.prod.yml:test/docker-compose.prod-test.yml .env
refuses "empty settings stop the deploy" scripts/deploy.sh prodtest-1
says "SMTP_HOST is empty"
put BASE_DOMAIN vendora.localhost .env
put SMTP_HOST mail .env.api; put SMTP_PORT 1025 .env.api
put SMTP_USERNAME test .env.api; put SMTP_PASSWORD test .env.api
put MAIL_FROM 'Vendora <no-reply@vendora.localhost>' .env.api
refuses "a missing ACME_EMAIL stops the deploy" scripts/deploy.sh prodtest-1
says "ACME_EMAIL"
put ACME_EMAIL nobody@vendora.localhost .env

compose="$(docker compose -f docker-compose.yml -f docker-compose.prod.yml config --format json)"
equals "$(grep -c '"published"' <<<"$compose")" 3 "only Caddy has public ports (80, 443 and 443/udp)"
if grep -q mailpit <<<"$compose"; then fail "no Mailpit in production"; fi
ok "no Mailpit in production"
if grep -q '"build"' <<<"$compose"; then fail "nothing can be built on the server"; fi
ok "nothing can be built on the server"

put BASE_DOMAIN other.localhost .env
refuses "a storefront for another domain is refused" scripts/deploy.sh prodtest-1
says "BASE_DOMAIN is 'other.localhost'"
put BASE_DOMAIN vendora.localhost .env
refuses "a version that was not loaded is refused" scripts/deploy.sh 9.9.9
says "load-images.sh"
equals "$(docker ps -aq --filter "label=com.docker.compose.project=$P" | wc -l | tr -d ' ')" 0 "nothing was started until now"

passes "first start" scripts/deploy.sh prodtest-1
says "no database to back up"
equals "$(running)" prodtest-1 ".env has the version that runs"
equals "$(docker compose exec -T api printenv SPRING_PROFILES_ACTIVE VENDORA_ENV | xargs)" "prod prod" "profile prod, VENDORA_ENV=prod"
equals "$(sql 'SELECT count(*) FROM companies')/$(sql 'SELECT count(*) FROM users')" 0/0 "no demo data"
equals "$(docker compose exec -T postgres psql -U postgres -tAc 'SHOW shared_buffers' </dev/null)" 160MB "PostgreSQL has the small settings"
for s in caddy api storefront postgres redis; do
  equals "$(docker inspect -f '{{.HostConfig.RestartPolicy.Name}}' "$P-$s-1")" unless-stopped "$s starts again after a reboot"
done
version() { docker compose exec -T "$1" printenv "$2" </dev/null | tr -d v; }
for image in "caddy:$(version caddy CADDY_VERSION)" "postgres:$(version postgres PG_VERSION)" "redis:$(version redis REDIS_VERSION)"; do
  grep -q "image: $image-alpine$" docker-compose.prod.yml || fail "production has the tested version $image"
  ok "production has the tested version $image"
done
for path in docs docs/openapi.json; do
  grep -q '^40[14]$' <<<"$(ask -o /dev/null -w '%{http_code}' "$API/$path")" || fail "Swagger is closed: $path"
done
ok "Swagger is closed"

ask -f -o /dev/null -H 'Content-Type: application/json' -d '{"email":"owner@vendora.localhost","password":"Prodtest-9f3k-Zq","fullName":"Test","shopName":"Test","slug":"prod-test","shopType":"RETAIL_QUEUE","locale":"th"}' "$API/signup" || fail "signup"
for _ in $(seq 20); do [ "$(sql "SELECT count(*) FROM notification_outbox WHERE attempts > 0")" = 0 ] || break; sleep 1; done
sql "SELECT last_error FROM notification_outbox" >"$T/out"
says STARTTLS
equals "$(docker compose exec -T mail wget -qO- http://127.0.0.1:8025/api/v1/messages </dev/null | sed 's/.*"total":\([0-9]*\).*/\1/')" 0 "no mail leaves without encryption"

passes "update" scripts/deploy.sh prodtest-2
equals "$(tail -1 "$T/out" | grep -c 'only on this server')" 1 "the last line warns that there is no copy of the backup elsewhere"
equals "$(running) $(image api) $(image storefront)" "prodtest-2 vendora-api:prodtest-2 vendora-storefront:prodtest-2" "the new version runs"
equals "$(find backups -name 'vendora-pre-deploy-prodtest-2-*.dump' | wc -l | tr -d ' ')" 1 "there is a backup from before the update"

echo "BACKUP_REMOTE=$T/remote" >.env.backup
before="$(docker ps -q --no-trunc --filter "label=com.docker.compose.project=$P" | sort)"
refuses "a failed backup stops the deploy" scripts/deploy.sh prodtest-1
says "Nothing was changed"
equals "$(docker ps -q --no-trunc --filter "label=com.docker.compose.project=$P" | sort)" "$before" "the same containers are still running"
rm .env.backup

cp Caddyfile "$T/Caddyfile" && echo "broken {" >>Caddyfile
refuses "a broken Caddyfile stops the deploy" scripts/deploy.sh prodtest-1
says "unexpected EOF\|Caddyfile:"
cp "$T/Caddyfile" Caddyfile
refuses "the running version cannot be loaded over" scripts/load-images.sh images/vendora-prodtest-2.tar.gz
says "loaded already"

start=$SECONDS
refuses "a version that does not start fails the deploy" scripts/deploy.sh prodtest-3
says "broken on purpose"
says "Version prodtest-2 is running again"
says "Migrations of prodtest-3 stay in the database"
equals "$(running) $(image api) $(image storefront)" "prodtest-2 vendora-api:prodtest-2 vendora-storefront:prodtest-2" "back on the version before in $((SECONDS - start))s"
equals "$(sql 'SELECT slug FROM companies')" prod-test "the data is still there"

passes "update with a migration that the version before cannot read" scripts/deploy.sh prodtest-5
cp "$T/out" "$T/deployed"
dump="$(find backups -name 'vendora-pre-deploy-prodtest-5-*.dump')"
sql "UPDATE companies SET name = 'saved after the update'"
refuses "the version before does not start on it" scripts/deploy.sh prodtest-2
equals "$(running)" prodtest-5 "the new version still runs"
before="$(docker inspect -f '{{.Id}} {{.State.StartedAt}}' "$P-api-1")"
refuses "a restore for a version that is not loaded" restore "$dump" 9.9.9
says "vendora-api:9.9.9"
equals "$(docker inspect -f '{{.Id}} {{.State.StartedAt}}' "$P-api-1")" "$before" "the API was not stopped for that"
passes "return to the version before, with its database" restore "$dump" prodtest-2
equals "$(running) $(image api) $(image storefront)" "prodtest-2 vendora-api:prodtest-2 vendora-storefront:prodtest-2" "the version before runs"
equals "$(docker inspect -f '{{.State.Health.Status}}' "$P-api-1")" healthy "the API is healthy"
equals "$(sql "SELECT count(*) FROM flyway_schema_history WHERE version = '900'")" 0 "the migration is gone"
grep -qF "scripts/restore.sh $dump prodtest-2" "$T/deployed" || fail "deploy.sh printed exactly this command"
ok "deploy.sh printed exactly this command"
undo="$(sed -n 's/.*put it back: *scripts.restore.sh //p' "$T/out")"
equals "${undo#* }" prodtest-5 "the way back names the version that fits the kept database"
passes "undo" restore $undo
equals "$(running) $(sql 'SELECT name FROM companies')" "prodtest-5 saved after the update" "everything saved after the update is there again"
passes "and back once more" restore "$dump" prodtest-2

echo "# changed" >>Caddyfile
passes "deploy of the same version with a new Caddyfile" scripts/deploy.sh prodtest-2
docker compose exec -T caddy cat /etc/caddy/Caddyfile </dev/null | grep -q '^# changed' || fail "Caddy uses the new Caddyfile"
ok "Caddy uses the new Caddyfile"

# Work for every service, then the highest memory use since the start of each container.
for _ in $(seq 8); do
  (for _ in $(seq 60); do
    ask -o /dev/null https://vendora.localhost:18443/ ; ask -o /dev/null https://vendora.localhost:18443/s/prod-test
    ask -o /dev/null "$API/public/messages?locale=th"; ask -o /dev/null "$API/public/shops/prod-test"
  done) &
done
for n in $(seq 15); do
  ask -o /dev/null -H 'Content-Type: application/json' -d "{\"email\":\"a$n@vendora.localhost\",\"password\":\"wrong\"}" "$API/auth/login" &
done
wait
passes "backup while the services are warm" scripts/backup.sh
echo "Memory in MB: now / highest / limit / killed for memory"
for s in caddy api storefront postgres redis; do
  docker compose exec -T "$s" sh -c 'cd /sys/fs/cgroup; m=1048576; echo "$(($(cat memory.current)/m)) / $(($(cat memory.peak)/m)) / $(($(cat memory.max)/m)) / $(sed -n "s/^oom_kill //p" memory.events)"' </dev/null |
    sed "s/^/$(printf '%-11s' "$s")/" | tee -a "$T/memory"
done
equals "$(sed 's/.* //' "$T/memory" | sort -u)" 0 "no service was killed for memory"
# A new server before the DNS points to it: the authority for the certificate cannot be reached (nothing listens there).
docker compose down -v >/dev/null 2>&1
export TEST_CADDY_TLS="acme_ca https://127.0.0.1:1/directory"
put BASE_DOMAIN vendora.test .env
put VENDORA_TAG "" .env
passes "first start without a certificate" scripts/deploy.sh prodtest-4
says "no trusted certificate"
equals "$(running)" prodtest-4 ".env has the version that runs, also without a certificate"
passes "backup on the new server" scripts/backup.sh move
passes "restore on the new server" restore backups/vendora-move.dump
equals "$(docker inspect -f '{{.State.Health.Status}}' "$P-api-1")" healthy "the API is healthy after the restore"
passes "update without a certificate" scripts/deploy.sh prodtest-4
equals "$(docker compose ps -q | wc -l | tr -d ' ')" 6 "everything is still running"
echo "Production test passed"
