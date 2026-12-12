#!/usr/bin/env python3
"""Serve the team board on this computer only and store the owner's orders for the PM.
python3 serve.py   then open http://127.0.0.1:18090/"""
import datetime
import json
import pathlib
import secrets
import subprocess
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

sys.dont_write_bytecode = True
import board  # noqa: E402

PORT = 18090
PAGE = pathlib.Path(__file__).resolve().with_name("board.html")
TEAM = pathlib.Path(__file__).resolve().parents[3] / ".team"
INBOX = TEAM / "inbox.jsonl"
ALIVE = TEAM / "pm-alive"
TOKEN = secrets.token_urlsafe(32)
HOSTS = {f"127.0.0.1:{PORT}", f"localhost:{PORT}"}
MAX_TEXT = 4000
MAX_BODY = 32 * 1024
CSP = ("default-src 'none'; script-src 'self' 'unsafe-inline'; style-src 'unsafe-inline'; img-src 'self' data:; "
       "connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")


def inbox():
    return [json.loads(line) for line in INBOX.read_text().splitlines()] if INBOX.exists() else []


STARTED = time.time()
# Runs inside open pages: an outdated one loads itself again, but not while the owner is typing or reading a card.
RELOAD = (";(()=>{const v=%s,t=document.getElementById('ot');if(window.PAGE===v||window.SENDING||document.querySelector('dialog[open]')"
          "||t&&t.value&&document.activeElement===t||document.getElementById('rt')?.value)return;try{sessionStorage.draft=t?t.value:''}catch{}location.reload()})()")


def version():
    return f"{STARTED}-{PAGE.stat().st_mtime}"


synced = {"at": 0.0, "file": 0.0, "text": ""}


# The frontend part comes fresh from git at most every 10 seconds; the file itself is not changed.
def board_text():
    if time.time() - synced["at"] > 10 or synced["file"] != board.FILE.stat().st_mtime:
        b = board.load()
        try:
            board.front(b, b.get("updatedAt"))
        except (subprocess.CalledProcessError, OSError, KeyError):
            pass
        synced.update(at=time.time(), file=board.FILE.stat().st_mtime, text=board.PREFIX + json.dumps(b, ensure_ascii=False))
    return synced["text"]


class Handler(BaseHTTPRequestHandler):
    timeout = 10

    # Another website can reach 127.0.0.1 through the browser; it cannot send our Host, Origin and token.
    def do_GET(self):
        if self.headers.get("Host") not in HOSTS:
            return self.reply(403, "text/plain", "forbidden")
        path = self.path.split("?")[0]
        if path == "/":
            script = f"<script>window.TOKEN={json.dumps(TOKEN)};window.PAGE={json.dumps(version())}</script></head>"
            return self.reply(200, "text/html", PAGE.read_text().replace("</head>", script, 1))
        if path == "/.team/board-data.js":
            # A script tag on another website sends our Host too; only Sec-Fetch-Site tells it apart.
            if self.headers.get("Sec-Fetch-Site", "same-origin") != "same-origin":
                return self.reply(403, "text/plain", "forbidden")
            alive = ALIVE.exists() and time.time() - ALIVE.stat().st_mtime < 15
            extra = f";window.INBOX={json.dumps(inbox()[-40:])};window.PM_ALIVE={json.dumps(alive)}" + RELOAD % json.dumps(version())
            return self.reply(200, "text/javascript", (board_text() if board.FILE.exists() else "window.BOARD={}") + extra)
        return self.reply(404, "text/plain", "not found")

    def do_POST(self):
        token = self.headers.get("X-Board-Token", "")
        if (self.headers.get("Host") not in HOSTS
                or self.headers.get("Origin") not in {"http://" + h for h in HOSTS}
                or not secrets.compare_digest(token.encode(), TOKEN.encode())):
            return self.reply(403, "text/plain", "forbidden")
        if self.path != "/order":
            return self.reply(404, "text/plain", "not found")
        length = self.headers.get("Content-Length", "")
        if not length.isdigit() or int(length) > MAX_BODY:
            return self.reply(413, "text/plain", "too large")
        try:
            sent = json.loads(self.rfile.read(int(length)))
            text, to = sent["text"].strip(), sent.get("re")
        except (ValueError, KeyError, TypeError, AttributeError):
            return self.reply(400, "text/plain", "bad request")
        if not text or len(text) > MAX_TEXT:
            return self.reply(400, "text/plain", "empty or too long")
        first = next((o for o in inbox() if o["id"] == to), None) if to else None
        if to and not first:
            return self.reply(400, "text/plain", "unknown message")
        order = {"id": secrets.token_hex(4), "text": text,
                 "at": datetime.datetime.now().astimezone().isoformat(timespec="seconds")}
        if first:
            order["re"] = first.get("re", first["id"])
        TEAM.mkdir(exist_ok=True)
        with INBOX.open("a") as f:
            f.write(json.dumps(order) + "\n")
        return self.reply(200, "application/json", json.dumps({"id": order["id"]}))

    def reply(self, status, kind, body):
        data = body.encode()
        self.send_response(status)
        self.send_header("Content-Type", kind + "; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Security-Policy", CSP)
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Cross-Origin-Resource-Policy", "same-origin")
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    print(f"http://127.0.0.1:{PORT}/", flush=True)
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
