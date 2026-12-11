#!/usr/bin/env python3
"""Uji alur Tracking Teman ke worker PRODUKSI (yang dipakai APK v0.1.1), pakai UA mirip browser
supaya tidak kena Cloudflare 1010. Data uji dihapus lagi di akhir lewat /leave."""
import json
import subprocess
import sys
from datetime import date

P = sys.argv[1] if len(sys.argv) > 1 else "https://monevwidget-donations.minda.workers.dev"
UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"


def call(method, path, body=None, creds=None):
    cmd = [
        "curl", "-s", "-m", "25", "-w", "\n%{http_code}", "-A", UA,
        "-H", "Content-Type: application/json",
        "-X", method, f"{P}/api/buddy/{path}",
    ]
    if creds:
        cmd += ["-H", f"Authorization: Buddy {creds['handle']}.{creds['secret']}"]
    if body is not None:
        cmd += ["-d", json.dumps(body)]
    out = subprocess.run(cmd, capture_output=True, text=True).stdout
    raw, _, code = out.rpartition("\n")
    try:
        parsed = json.loads(raw) if raw.strip() else None
    except json.JSONDecodeError:
        parsed = raw
    return int(code or 0), parsed


made = []
print(f"Target: {P}\n")

s, a = call("POST", "register", {"nickname": "UjiSrv-A"})
print(f"register A          : {s} {json.dumps(a)[:120]}")
made.append(a)
s, b = call("POST", "register", {"nickname": "UjiSrv-B"})
print(f"register B          : {s} {json.dumps(b)[:120]}")
made.append(b)
if s != 201:
    sys.exit("register gagal, berhenti")

ca = {"handle": a["handle"], "secret": a["secret"]}
cb = {"handle": b["handle"], "secret": b["secret"]}

s, r = call("POST", "request", {"code": b["handle"]}, ca)
print(f"request A->B        : {s} {json.dumps(r)[:150]}")
s, f = call("GET", "friends", None, cb)
print(f"friends B           : {s} pending_in={json.dumps(f.get('pending_in')) if isinstance(f, dict) else f}")
s, r = call("POST", "respond", {"from": a["handle"], "accept": True}, cb)
print(f"respond accept      : {s} {json.dumps(r)[:150]}")
s, r = call("POST", "status", {"date": date.today().isoformat(), "status": "FILLED", "streak": 3}, ca)
print(f"push status A       : {s} {json.dumps(r)[:120]}")
s, f = call("GET", "friends", None, cb)
print(f"friends B (final)   : {s} {json.dumps(f)[:300]}")

print("\n-- bersihkan data uji --")
for c in made:
    if isinstance(c, dict) and "handle" in c:
        s, r = call("POST", "leave", {}, {"handle": c["handle"], "secret": c["secret"]})
        print(f"leave {c['handle']}      : {s} {json.dumps(r)[:80]}")
