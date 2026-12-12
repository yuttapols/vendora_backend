#!/usr/bin/env bash
# Tests backup, encryption, offsite copy, clean-up and restore on throwaway containers and folders.
set -euo pipefail
cd "$(dirname "$0")/../.."
T="$(mktemp -d)"
mkdir -p "$T/project/deploy" "$T/remote" "$T/secret"
cp -R docker "$T/project/docker"
cp -R deploy/scripts "$T/project/deploy/scripts"
cp deploy/test/docker-compose.yml "$T/project/deploy/docker-compose.yml"
cd "$T/project/deploy"
trap 'kill "${PING_PID:-}" 2>/dev/null || true; docker compose down -v >/dev/null 2>&1; rm -rf "$T"' EXIT

ok() { echo "ok   $1"; }
fail() { echo "FAIL $1" >&2; cat "$T/out" >&2 2>/dev/null || true; exit 1; }
equals() { [ "$1" = "$2" ] || fail "$3 (expected $2, got $1)"; ok "$3"; }
passes() { local name="$1"; shift; "$@" >"$T/out" 2>&1 </dev/null || fail "$name"; ok "$name"; }
refuses() { local name="$1"; shift; if "$@" >"$T/out" 2>&1 </dev/null; then fail "$name"; fi; ok "$name"; }
sql() { docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U postgres -d vendora -qtAc "$1" </dev/null; }
count() { find "$@" -type f | wc -l | tr -d ' '; }
pings() { wc -l <"$T/pings" | tr -d ' '; }

docker compose up -d --wait >/dev/null 2>&1
sql "CREATE TABLE flyway_schema_history (version text, success boolean);
     INSERT INTO flyway_schema_history VALUES ('1', true);
     CREATE TABLE companies (id bigint PRIMARY KEY, name text);
     INSERT INTO companies VALUES (1, 'ร้านกาแฟ'), (2, 'บ้านส้มตำ');"

passes "without a remote the dump stays on this machine" scripts/backup.sh
grep -q "NOT sent" "$T/out" || fail "a missing remote is reported"
ok "a missing remote is reported"

export BACKUP_KEY_PASSPHRASE="test passphrase"
KEY="$T/secret/backup.key"
refuses "the private key cannot be created inside the project" scripts/backup-key.sh ./backup.key
passes "key pair is created" scripts/backup-key.sh "$KEY"
refuses "an existing key is not overwritten" scripts/backup-key.sh "$KEY"
grep -q "ENCRYPTED" "$KEY" || fail "the private key has a passphrase"
ok "the private key has a passphrase"

: >"$T/pings"
python3 - "$T/pings" "$T/port" <<'PY' &
import http.server, sys
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        open(sys.argv[1], "a").write(self.path + "\n"); self.send_response(200); self.end_headers()
    def log_message(self, *a): pass
s = http.server.HTTPServer(("127.0.0.1", 0), H)
open(sys.argv[2], "w").write(str(s.server_port)); s.serve_forever()
PY
PING_PID=$!
for _ in 1 2 3 4 5 6 7 8 9 10; do [ -s "$T/port" ] && break; sleep 0.3; done
printf 'BACKUP_REMOTE=%s\nBACKUP_PING_URL=http://127.0.0.1:%s/ping\n' "$T/remote" "$(cat "$T/port")" >.env.backup

rm -rf backups && mkdir backups
old() { echo old >"backups/$1"; touch -t "$2" "backups/$1"; }
old vendora-20250101-030000.dump 202501010300
old vendora-daily-20250101.dump 202501010300
old vendora-pre-deploy-0.0.1.dump 202501010300
old vendora-keep-me.dump 202501010300

mv "$T/remote" "$T/remote.off" && touch "$T/remote"
refuses "a failed upload fails the backup" scripts/backup.sh
equals "$(pings)" 0 "a failed backup does not report success"
[ -e backups/vendora-20250101-030000.dump ] || fail "nothing is deleted after a failed upload"
ok "nothing is deleted after a failed upload"
rm "$T/remote" && mv "$T/remote.off" "$T/remote"
rm -f backups/vendora-"$(date +%Y)"* backups/vendora-daily-"$(date +%Y)"*

passes "regular backup" scripts/backup.sh
for tier in regular daily weekly; do equals "$(count "$T/remote/$tier")" 1 "first run fills $tier"; done
equals "$(pings)" 1 "a good backup reports success"
for gone in vendora-20250101-030000 vendora-daily-20250101 vendora-pre-deploy-0.0.1; do
  [ ! -e "backups/$gone.dump" ] || fail "$gone is cleaned up"
  ok "$gone is cleaned up"
done
[ -e backups/vendora-keep-me.dump ] || fail "a labelled dump is never cleaned up"
ok "a labelled dump is never cleaned up"
equals "$(count backups ! -name 'vendora-*.dump')" 0 "no temporary files are left"
equals "$(find backups -type f -perm -004 -name "vendora-$(date +%Y)*" | wc -l | tr -d ' ')" 0 "dumps are private to their owner"

sleep 1
passes "second backup" scripts/backup.sh
equals "$(count "$T/remote/regular")" 2 "second run adds a regular copy"
equals "$(count "$T/remote/daily")/$(count "$T/remote/weekly")" 1/1 "one copy a day and a week"
passes "backup before a deploy" scripts/backup.sh pre-deploy-0.2.0
equals "$(count "$T/remote/labelled")" 1 "labelled copy is sent too"
equals "$(pings)" 2 "a labelled backup does not hide a dead cron"
refuses "the same label is not overwritten" scripts/backup.sh pre-deploy-0.2.0
refuses "a label cannot leave the folder" scripts/backup.sh ../../x
refuses "a label cannot look like a regular dump" scripts/backup.sh daily-20250101

offsite="$(cd "$T/remote" && find daily -type f)"
if LC_ALL=C grep -aqE 'PGDMP|companies' "$T/remote/$offsite"; then fail "the offsite copy is encrypted"; fi
ok "the offsite copy is encrypted"
passes "offsite list" scripts/offsite.sh list
grep -q "$offsite" "$T/out" || fail "the list shows the daily copy"
passes "offsite get" scripts/offsite.sh get "$offsite"
got="backups/offsite/$(basename "$offsite")"
refuses "no drill without the private key" scripts/restore-drill.sh "$got"
export BACKUP_KEY="$KEY"
passes "restore drill of the offsite copy" scripts/restore-drill.sh "$got"
grep -qE 'companies +2' "$T/out" || fail "the drill counts the rows"
ok "the drill counts the rows"
equals "$(docker ps -aq --filter name=vendora-restore-drill | wc -l | tr -d ' ')" 0 "the drill removes its database"

size="$(wc -c <"$got" | tr -d ' ')"
cp "$got" "$T/bad.dump.cms"
printf 'XXXX' | dd of="$T/bad.dump.cms" bs=1 seek=$((size / 2)) conv=notrunc 2>/dev/null
BEFORE="$(sql 'SELECT count(*) FROM companies')"
refuses "a changed file fails the drill" scripts/restore-drill.sh "$T/bad.dump.cms"
yes_restore() { echo yes | scripts/restore.sh "$1"; }
refuses "a changed file is not restored" yes_restore "$T/bad.dump.cms"
equals "$(sql 'SELECT count(*) FROM companies')" "$BEFORE" "the database is untouched after that"

sql "DELETE FROM companies WHERE id = 2; INSERT INTO companies VALUES (9, 'หลัง backup')"
passes "restore of the encrypted copy" yes_restore "$got"
equals "$(sql 'SELECT string_agg(id::text, $$,$$ ORDER BY id) FROM companies')" 1,2 "the data of the backup is back"

mv backup-public.pem "$T/secret/"
refuses "without the public key nothing is sent unencrypted" scripts/backup.sh
equals "$(count "$T/remote" ! -name '*.dump.cms')" 0 "only encrypted files are offsite"
echo "Backup test passed"
