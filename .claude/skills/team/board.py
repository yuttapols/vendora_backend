#!/usr/bin/env python3
"""Update the team board.
board.py now JOB TITLE ROUTE STEP | role NAME STATE NOTE [TASK] | urge NAME TEXT | log WHO TEXT [TASK]
board.py task ID STATUS [RESULT] | newtask ID ITERATION TITLE OWNER [AREA]
board.py brief TASK DETAIL DONE_WHEN | addstep TASK ROLE TEXT | step TASK NUMBER STATUS
board.py meet TOPIC ROLE [ROLE...] | endmeet
board.py ask TEXT ASSUMPTION | answer NUMBER TEXT
board.py help ROLE TEXT [HOW_TO_SOLVE [TASK]] | pass NUMBER | chat NUMBER (must be answered in the Claude chat) | reply NUMBER TEXT   (lead, then pm, then you)
board.py bug ROLE TEXT | assign NUMBER ROLE TEXT   (checker tells the lead, the lead orders the fix)
board.py front   (reads commits of ../vendora_frontend, never writes there)
board.py listen   (waits for an order typed on the board, prints it and ends) | order ID got|doing|done|ask [REPLY]"""
import datetime
import json
import os
import pathlib
import re
import subprocess
import sys
import time

FILE = pathlib.Path(__file__).resolve().parents[3] / ".team" / "board-data.js"
PREFIX = "window.BOARD="
INBOX = FILE.with_name("inbox.jsonl")
ALIVE = FILE.with_name("pm-alive")
FRONT = pathlib.Path(__file__).resolve().parents[4] / "vendora_frontend"
ROLES = {"pm", "backend-lead", "senior-backend", "database-engineer", "security", "devops", "frontend-lead", "frontend"}
KEEP_LOG = 40
AREAS = {"backend", "frontend", "devops", "team"}
OWNER_AREA = {"frontend": "frontend", "frontend-lead": "frontend", "devops": "devops"}
STATES = {"idle", "working", "passed", "returned", "blocked", "locked"}
STATUSES = {"wait", "doing", "review", "done", "blocked"}
ORDERS = {"got", "doing", "done", "ask"}


def git(*args):
    return subprocess.run(["git", "-C", str(FRONT), *args], capture_output=True, text=True, check=True).stdout


def front(b, now):
    moves = (line.split(" ", 1) for line in git("log", "-g", "--date=iso-strict", "--format=%gd %gs").splitlines())
    switched = next((at[6:-1].replace("Z", "+00:00") for at, what in moves if what.startswith("checkout:")), None)
    current = re.search(r"VDR-\d+", git("branch", "--show-current"))
    current = current.group() if current else None
    commits = {}
    for line in git("log", "--all", "--reverse", "--format=%h %s").splitlines():
        for task in re.findall(r"VDR-\d+", line):
            commits[task] = line.split()[0]
    for task, t in b["tasks"].items():
        # Git only fills in what nobody has posted: several tasks can share one branch, and a commit is not always the end.
        if t["owner"] != "frontend" or not task.startswith("VDR-") or t["status"] != "wait":
            continue
        t["status"] = "doing" if task == current else "done" if task in commits else "wait"
        t["result"] = t.get("result") or ("commit " + commits[task] if task in commits else "")
    # What the frontend PM posted after the last branch switch is newer than git.
    posted = b["roles"].get("frontend", {}).get("at")
    if posted and (not switched or datetime.datetime.fromisoformat(posted) >= datetime.datetime.fromisoformat(switched)):
        return
    busy = current in b["tasks"]
    b["roles"]["frontend"] = {
        "state": "working" if busy else "idle",
        "note": "branch ปัจจุบันใน git" if busy else "",
        "task": current if busy else None,
        "since": switched or now,
    }


# "1" and "Iteration 1" are the same iteration on the board.
def iteration(text):
    m = re.fullmatch(r"(?:it(?:er(?:ation)?)?\.?\s*)?0*(\d+)", text.strip(), re.I | re.A)
    return f"Iteration {m[1]}" if m else text.strip()


def start(b, role, note, task, now):
    old = b.setdefault("roles", {}).get(role, {})
    since = old["since"] if old.get("task") == task and "since" in old else now
    b["roles"][role] = {"state": "working", "note": note, "task": task, "since": since, "at": now}
    if role != "pm":
        b["tasks"][task]["owner"] = role


# Passed work is no longer in hand: the role is free and only remembers its last task.
def free(old, task, now):
    return {"state": "idle", "note": "", "task": None, "last": task or old.get("task") or old.get("last"), "since": now, "at": now}


def load():
    return json.loads(FILE.read_text()[len(PREFIX):]) if FILE.exists() else {}


# The page shows "PM is listening" while this loop touches the file.
def listen():
    while True:
        ALIVE.parent.mkdir(exist_ok=True)
        ALIVE.touch()
        known = load().get("orders", {})
        rows = [json.loads(line) for line in INBOX.read_text().splitlines()] if INBOX.exists() else []
        new = [r for r in rows if r["id"] not in known]
        if new:
            for r in new:
                if "re" in r:
                    r["before"] = [{"owner": o["text"], "pm": known.get(o["id"], {}).get("reply")}
                                   for o in rows[:rows.index(r)] if r["re"] in (o["id"], o.get("re"))]
            print(json.dumps(new, ensure_ascii=False, indent=1))
            return
        time.sleep(1)


def main(cmd, *a):
    if cmd == "listen":
        return listen()
    b = load()
    now = datetime.datetime.now().astimezone().isoformat(timespec="seconds")
    if cmd == "now":
        b["now"] = dict(zip(("job", "title", "route", "step"), a))
    elif cmd == "role" and a[0] in ROLES and a[1] in STATES:
        old = b.setdefault("roles", {}).get(a[0], {})
        task = a[3] if len(a) > 3 else None if a[1] in ("idle", "locked") else old.get("task")
        new = {"state": a[1], "note": a[2], "task": task, "at": now}
        new["since"] = old["since"] if task and task == old.get("task") and "since" in old else now
        if a[1] == "working" and old.get("urgent"):
            new["urgent"] = old["urgent"]
        b["roles"][a[0]] = free(old, task, now) if a[1] == "passed" else new
        if task in b.get("tasks", {}) and a[0] != "pm":
            b["tasks"][task]["owner"] = a[0]
    elif cmd == "urge":
        b["roles"][a[0]]["urgent"] = a[1]
    elif cmd == "meet" and len(a) > 1:
        b["meeting"] = {"topic": a[0], "who": list(a[1:])}
    elif cmd == "endmeet":
        b["meeting"] = None
    elif cmd == "log":
        b["log"] = (b.get("log", []) + [{"at": now, "who": a[0], "text": a[1], "task": a[2] if len(a) > 2 else None}])[-KEEP_LOG:]
    elif cmd == "newtask" and len(a) in (4, 5) and set(a[4:]) <= AREAS:
        b.setdefault("tasks", {})[a[0]] = {"iteration": iteration(a[1]), "title": a[2], "owner": a[3], "status": "wait",
                                            "area": a[4] if len(a) > 4 else OWNER_AREA.get(a[3], "backend")}
    elif cmd == "task" and a[1] in STATUSES:
        b["tasks"][a[0]]["status"] = a[1]
        if len(a) > 2:
            b["tasks"][a[0]]["result"] = a[2]
    elif cmd == "brief":
        b["tasks"][a[0]].update(brief=a[1], dod=a[2])
    elif cmd == "addstep" and a[1] in ROLES:
        b["tasks"][a[0]].setdefault("steps", []).append({"who": a[1], "text": a[2], "status": "wait"})
    elif cmd == "step" and a[2] in STATUSES:
        item = b["tasks"][a[0]]["steps"][int(a[1]) - 1]
        item["status"] = a[2]
        if a[2] == "doing":
            start(b, item["who"], item["text"], a[0], now)
        elif a[2] == "done" and b["roles"].get(item["who"], {}).get("note") == item["text"]:
            b["roles"][item["who"]] = free(b["roles"][item["who"]], a[0], now)
    elif cmd == "bug":
        role = b["roles"][a[0]]
        b.setdefault("helps", []).append(
            {"kind": "bug", "who": a[0], "text": a[1], "level": "lead", "task": role.get("task") or role.get("last"), "at": now})
        role.update(state="returned", at=now)
        print("bug number", len(b["helps"]), "waits for lead")
    elif cmd == "assign" and a[1] in ROLES:
        ask = b["helps"][int(a[0]) - 1]
        ask["answer"] = "Lead มอบให้ " + a[1] + ": " + a[2]
        b["tasks"][ask["task"]].setdefault("steps", []).append({"who": a[1], "text": a[2], "status": "doing"})
        start(b, a[1], a[2], ask["task"], now)
        b["order"] = {"to": a[1], "text": a[2], "at": now}
    elif cmd == "help":
        role = b["roles"][a[0]]
        level = {"backend-lead": "pm", "pm": "you"}.get(a[0], "lead")
        b.setdefault("helps", []).append(
            {"who": a[0], "text": a[1], "how": a[2] if len(a) > 2 else "", "level": level,
             "task": a[3] if len(a) > 3 else role.get("task") or role.get("last"), "at": now})
        role.update(state="blocked", task=b["helps"][-1]["task"], note=a[1], at=now)
        print("help number", len(b["helps"]), "waits for", level)
    elif cmd == "pass":
        ask = b["helps"][int(a[0]) - 1]
        ask["level"] = {"lead": "pm", "pm": "you"}.get(ask["level"], "you")
        print("now waits for", ask["level"])
    elif cmd == "chat":
        b["helps"][int(a[0]) - 1]["chat"] = True
    elif cmd == "reply":
        ask = b["helps"][int(a[0]) - 1]
        ask["answer"] = a[1]
        if not any(h["who"] == ask["who"] and "answer" not in h for h in b["helps"]):
            b["roles"][ask["who"]]["state"] = "working"
    elif cmd == "front":
        front(b, now)
    elif cmd == "order" and a[1] in ORDERS:
        order = b.setdefault("orders", {}).setdefault(a[0], {})
        order.update(state=a[1], at=now)
        if len(a) > 2:
            order["reply"] = a[2]
    elif cmd == "ask":
        b.setdefault("questions", []).append({"text": a[0], "assumption": a[1]})
    elif cmd == "answer":
        b["questions"][int(a[0]) - 1]["answer"] = a[1]
    else:
        sys.exit(__doc__)
    b["updatedAt"] = now
    FILE.parent.mkdir(exist_ok=True)
    tmp = FILE.with_suffix(".tmp")
    tmp.write_text(PREFIX + json.dumps(b, ensure_ascii=False, indent=1))
    os.replace(tmp, FILE)


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    main(*sys.argv[1:])
