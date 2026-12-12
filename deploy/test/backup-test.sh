#!/usr/bin/env bash
# Tests backup, encryption, offsite copy, clean-up and restore on throwaway containers and folders.
set -euo pipefail
cd "$(dirname "$0")/../.."
T="$(mktemp -d)"
P=vendora-backup-test
export COMPOSE_PROJECT_NAME="$P"
. deploy/test/cleanup.sh
mkdir -p "$T/project/deploy" "$T/remote" "$T/secret"
cp -R docker .gitignore "$T/project/"
cp deploy/.env.backup.example "$T/project/"
cp -R deploy/scripts "$T/project/deploy/scripts"
cp deploy/test/docker-compose.yml "$T/project/deploy/docker-compose.yml"
cd "$T/project/deploy"

ok() { echo "ok   $1"; }
fail() { echo "FAIL $1" >&2; cat "$T/out" >&2 2>/dev/null || true; exit 1; }
equals() { [ "$1" = "$2" ] || fail "$3 (expected $2, got $1)"; ok "$3"; }
passes() { local name="$1"; shift; "$@" >"$T/out" 2>&1 </dev/null || fail "$name"; ok "$name"; }
refuses() { local name="$1"; shift; if "$@" >"$T/out" 2>&1 </dev/null; then fail "$name"; fi; ok "$name"; }
sql() { docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U postgres -d vendora -qtAc "$1" </dev/null; }
count() { find "$@" -type f | wc -l | tr -d ' '; }
says() { grep -q -- "$1" "$T/out" || fail "it says: $1"; ok "it says: $1"; }
shim() { mkdir -p "$T/bin"; printf '#!/usr/bin/env bash\n%s\n' "$2" >"$T/bin/$1"; chmod +x "$T/bin/$1"; } # for: PATH="$T/bin:$PATH"
pings() { wc -l <"$T/pings" | tr -d ' '; }

docker compose up -d --wait >/dev/null 2>&1
sql "CREATE TABLE flyway_schema_history (version text, success boolean);
     INSERT INTO flyway_schema_history VALUES ('1', true);
     CREATE TABLE companies (id bigint PRIMARY KEY, name text);
     INSERT INTO companies VALUES (1, 'ร้านกาแฟ'), (2, 'บ้านส้มตำ');
     CREATE TABLE filler AS SELECT md5(n::text) FROM generate_series(1, 45000) n;"

passes "without a remote the dump stays on this machine" scripts/backup.sh
says "NOT sent"
real="$(command -v docker)"
shim docker "case \"\$*\" in *pg_dump*) '$real' \"\$@\" | head -c 500000 ;; *) exec '$real' \"\$@\" ;; esac"
refuses "a dump that was cut off is not a backup" env PATH="$T/bin:$PATH" scripts/backup.sh cut-off
rm -r "$T/bin"

export BACKUP_KEY_PASSPHRASE="test passphrase"
KEY="$T/secret/backup.key"
shim openssl 'echo "LibreSSL 3.3.6"'
refuses "the openssl of macOS is refused" env PATH="$T/bin:$PATH" scripts/backup-key.sh "$KEY"
says "brew install"
refuses "also for decryption" env PATH="$T/bin:$PATH" BACKUP_KEY=/etc/hosts scripts/decrypt-backup.sh x -
says "brew install"
rm -r "$T/bin"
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
PIDS=$!
for _ in 1 2 3 4 5 6 7 8 9 10; do [ -s "$T/port" ] && break; sleep 0.3; done
settings() { # BACKUP_REMOTE, BACKUP_PING_URL; written into the example the way a person does it
  local url; url="$(sed 's/&/\\&/g' <<<"$2")"
  sed "s|^BACKUP_REMOTE=|&$1|; s|^BACKUP_PING_URL='\{0,1\}|&$url|" ../.env.backup.example >.env.backup
}
PING="http://127.0.0.1:$(cat "$T/port")/ping?status=up&msg=OK&ping="
settings "$T/remote" "$PING"

rm -rf backups && mkdir backups
old() { echo old >"backups/$1"; touch -t "$2" "backups/$1"; }
old vendora-20250101-030000.dump 202501010300
old vendora-daily-20250101.dump 202501010300
old vendora-pre-deploy-0.0.1.dump 202501010300
old vendora-keep-me.dump 202501010300

chmod 500 "$T/remote"
refuses "a failed upload fails the backup" scripts/backup.sh
chmod 700 "$T/remote"
for remote in vendora-backups/prod "$T/not-mounted/vendora"; do
  settings "$remote" "$PING"
  sleep 1
  refuses "BACKUP_REMOTE=${remote##*/T/} is refused" scripts/backup.sh
  says "NOT sent"
done
[ ! -e vendora-backups ] && [ ! -e "$T/not-mounted" ] || fail "no folder is made on this machine"
ok "no folder is made on this machine"
settings "$T/remote" "$PING"
sleep 1
refuses "a dump that is too large to decrypt fails the backup" env BACKUP_MAX_MB=0 scripts/backup.sh too-large
says "could not be decrypted"
[ -s backups/vendora-too-large.dump ] || fail "the large dump is kept here"
ok "the large dump is kept here"
equals "$(count "$T/remote")" 0 "nothing was sent"
within() { # seconds, command: a command that is still busy then is stopped and counts as a success that nobody expects
  python3 -c 'import os, signal, subprocess, sys
p = subprocess.Popen(sys.argv[2:], start_new_session=True)
try: sys.exit(p.wait(int(sys.argv[1])))
except subprocess.TimeoutExpired: os.killpg(p.pid, signal.SIGKILL); p.wait(); print("still busy")' "$@"
}
settings r2:bucket/folder "$PING"
sed "s|_ENDPOINT=|&http://127.0.0.1:1|; s|_KEY_ID=|&x|; s|_ACCESS_KEY=|&x|" .env.backup >"$T/r2" && cp "$T/r2" .env.backup
refuses "storage that does not answer fails the backup within a minute" within 60 scripts/backup.sh no-answer
settings "$T/remote" "$PING"
equals "$(pings)" 0 "a failed backup does not report success"
[ -e backups/vendora-20250101-030000.dump ] || fail "nothing is deleted after a failed upload"
ok "nothing is deleted after a failed upload"
rm -f backups/vendora-"$(date +%Y)"* backups/vendora-daily-"$(date +%Y)"*
old vendora-20250101-090000.dump.part 202501010900

passes "regular backup" scripts/backup.sh
for tier in regular daily weekly; do equals "$(count "$T/remote/$tier")" 1 "first run fills $tier"; done
equals "$(pings)" 1 "a good backup reports success"
for gone in vendora-20250101-030000 vendora-daily-20250101 vendora-pre-deploy-0.0.1; do
  [ ! -e "backups/$gone.dump" ] || fail "$gone is cleaned up"
  ok "$gone is cleaned up"
done
[ -e backups/vendora-keep-me.dump ] || fail "a labelled dump is never cleaned up"
ok "a labelled dump is never cleaned up"
equals "$(count backups ! -name 'vendora-*.dump' ! -name sent.txt)" 0 "no temporary files are left"
equals "$(find backups -type f -perm -004 -name "vendora-$(date +%Y)*" | wc -l | tr -d ' ')" 0 "dumps are private to their owner"

sleep 1
passes "second backup" env BACKUP_MAX_MB=1 scripts/backup.sh
says "almost too large"
equals "$(count "$T/remote/regular")" 2 "second run adds a regular copy"
equals "$(count "$T/remote/daily")/$(count "$T/remote/weekly")" 1/1 "one copy a day and a week"
for tier in daily weekly; do
  copy="$(find "$T/remote/$tier" -type f)"
  head -c 500 "$copy" >"$T/short" && cat "$T/short" >"$copy"
done
sleep 1
passes "a backup after the daily and weekly copies were damaged" scripts/backup.sh
equals "$(find "$T/remote/daily" "$T/remote/weekly" -type f -size +2 | wc -l | tr -d ' ')" 2 "good ones are sent next to them"
sleep 1
passes "the backup after that" env BACKUP_DISK_WARN=0 scripts/backup.sh
says "the disk is"
equals "$(count "$T/remote/daily")/$(count "$T/remote/weekly")" 2/2 "the good ones are not sent again"
find "$T/remote/daily" "$T/remote/weekly" -type f ! -size +2 -delete
settings "$T/remote" ""
sleep 1
passes "a backup without a monitor" scripts/backup.sh
says "BACKUP_PING_URL"
settings "$T/remote" "$PING"
equals "$(pings)" 4 "every good regular backup was reported"
passes "backup before a deploy" scripts/backup.sh pre-deploy-0.2.0
equals "$(count "$T/remote/labelled")" 1 "labelled copy is sent too"
equals "$(pings)" 4 "a labelled backup does not hide a dead cron"
refuses "the same label is not overwritten" scripts/backup.sh pre-deploy-0.2.0
says "Use another label"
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
says "is kept as"
kept="$(sed -n 's/.*is kept as //p' "$T/out")"
passes "undo of the restore" yes_restore "$kept"
says "free disk"
equals "$(sql 'SELECT string_agg(id::text, $$,$$ ORDER BY id) FROM companies')" 1,9 "the data from before the restore is back"
grep -qF "dropdb -U postgres" "$T/out" || fail "it says how to delete the kept database"
ok "it says how to delete the kept database"

admin() { docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U postgres -d postgres -qtAc "$1" </dev/null; }
admin "CREATE DATABASE empty"
docker compose exec -T postgres pg_dump -U postgres -Fc empty >backups/vendora-empty.dump </dev/null
refuses "a dump of an empty database is not restored" yes_restore backups/vendora-empty.dump
says "not a complete Vendora database"
equals "$(admin "SELECT count(*) FROM pg_database WHERE datname = 'vendora_restoring'")" 0 "what was loaded of it is deleted"
equals "$(sql 'SELECT string_agg(id::text, $$,$$ ORDER BY id) FROM companies')" 1,9 "the database is untouched after that too"

# Somebody looks into both databases while the names change.
for name in vendora vendora_restoring; do
  (for _ in $(seq 100); do
    docker compose exec -T postgres psql -U postgres -d "$name" -c 'SELECT pg_sleep(60)' </dev/null >/dev/null 2>&1 || true
    sleep 0.1
  done) &
  SESSIONS="${SESSIONS:-} $!"
  PIDS="$PIDS $!"
done
passes "restore with open sessions" yes_restore "$got"
kill $SESSIONS 2>/dev/null || true
equals "$(sql 'SELECT string_agg(id::text, $$,$$ ORDER BY id) FROM companies')" 1,2 "the data of the backup is there"

shim docker "case \"\$*\" in *FLUSHALL*) exit 1 ;; *) exec '$real' \"\$@\" ;; esac"
refuses "a restore that breaks off after the change" env PATH="$T/bin:$PATH" bash -c 'echo yes | scripts/restore.sh "$1"' - "$got"
says "is kept as"
says "THE DATABASE IS REPLACED"
shim docker "case \"\$*\" in *'RENAME TO'*) exit 1 ;; *) exec '$real' \"\$@\" ;; esac"
refuses "a change of names that fails" env PATH="$T/bin:$PATH" bash -c 'echo yes | scripts/restore.sh "$1"' - "$got"
says "Nothing changed"
equals "$(docker inspect -f '{{.State.Running}}' "$P-api-1")" true "the API runs again after that"
shim docker "case \"\$*\" in *'stop api'*) '$real' \"\$@\"; kill -TERM \$PPID ;; *) exec '$real' \"\$@\" ;; esac"
refuses "a restore that is interrupted" env PATH="$T/bin:$PATH" bash -c 'echo yes | scripts/restore.sh "$1"' - "$got"
says "THE API IS STOPPED"
equals "$(admin "SELECT count(*) FROM pg_database WHERE datname = 'vendora_restoring'")" 0 "it leaves no half-loaded database"
rm -r "$T/bin"
passes "the restore after that" yes_restore "$got"
listed="$(grep -oE 'vendora_before_restore_[0-9_]+ +\|' "$T/out" | sort -u | wc -l | tr -d ' ')"
equals "$listed" "$(admin "SELECT count(*) FROM pg_database WHERE datname LIKE 'vendora_before_restore_%'")" "all kept databases are listed"

admin "DROP DATABASE vendora WITH (FORCE)"
passes "restore when there is no database at all" yes_restore "$got"
equals "$(sql 'SELECT count(*) FROM companies')" 2 "the data is there again"

mv backup-public.pem "$T/secret/"
refuses "without the public key nothing is sent unencrypted" scripts/backup.sh
equals "$(count "$T/remote" ! -name '*.dump.cms')" 0 "only encrypted files are offsite"
git init -q ..
for file in vendora.dump vendora.dump.cms ../backup.key; do
  git check-ignore -q "$file" || fail "git ignores $file"
  ok "git ignores $file"
done
echo "Backup test passed"
