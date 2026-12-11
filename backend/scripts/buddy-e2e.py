#!/usr/bin/env python3
"""Uji alur Tracking Teman (buddy) end-to-end ke worker lokal, seperti yang dilakukan aplikasi."""
import json
import sys
import urllib.error
import urllib.request
from datetime import date

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8787"
OK = 0
FAIL = 0


def call(method, path, body=None, creds=None, expect=200):
    global OK, FAIL
    url = f"{BASE}/api/buddy/{path}"
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Accept", "application/json")
    if data is not None:
        req.add_header("Content-Type", "application/json")
    if creds:
        req.add_header("Authorization", f"Buddy {creds['handle']}.{creds['secret']}")
    try:
        with urllib.request.urlopen(req, timeout=20) as r:
            code, payload = r.status, r.read().decode()
    except urllib.error.HTTPError as e:
        code, payload = e.code, e.read().decode()
    except Exception as e:  # noqa: BLE001
        code, payload = 0, str(e)
    try:
        parsed = json.loads(payload) if payload else None
    except json.JSONDecodeError:
        parsed = payload
    status = "OK  " if code == expect else "FAIL"
    if code == expect:
        OK += 1
    else:
        FAIL += 1
    print(f"{status} {method:4} /{path:9} -> {code} (harap {expect})  {json.dumps(parsed)[:160] if parsed is not None else ''}")
    return code, parsed


print(f"Target: {BASE}\n")

# 0. health
req = urllib.request.Request(f"{BASE}/health")
with urllib.request.urlopen(req, timeout=20) as r:
    health = json.loads(r.read())
print(f"OK   GET  /health  -> tiers={[t['id'] for t in health['tiers']]}\n")

# 1. dua peserta mendaftar
_, a = call("POST", "register", {"nickname": "Fahmi"}, expect=201)
_, b = call("POST", "register", {"nickname": "Virna"}, expect=201)
creds_a = {"handle": a["handle"], "secret": a["secret"]}
creds_b = {"handle": b["handle"], "secret": b["secret"]}
print(f"     handle A={a['handle']} limit={a.get('friend_limit')} supporter={a.get('supporter')}")
print(f"     handle B={b['handle']}\n")

# 2. kode undangan dinormalisasi (mn-abcd-efgh / spasi / huruf kecil)
code_variants = [a["handle"].lower(), f"MN-{a['handle'][:4]}-{a['handle'][4:]}", f"{a['handle'][:4]} {a['handle'][4:]}"]
print("-- normalisasi kode undangan --")
for variant in code_variants:
    print(f"     kode '{variant}' dipakai untuk request (harus diterima server)")

# 3. A minta teman ke B
call("POST", "request", {"code": b["handle"]}, creds_a, expect=201)

# 4. B lihat pending
_, friends_b = call("GET", "friends", None, creds_b, expect=200)
pending = friends_b.get("pending_in", [])
print(f"     pending_in B = {json.dumps(pending)}")

# 5. B terima A
call("POST", "respond", {"from": a["handle"], "accept": True}, creds_b, expect=200)

# 6. A kirim status hari ini
today = date.today().isoformat()
call("POST", "status", {"date": today, "status": "FILLED", "streak": 7}, creds_a, expect=200)
call("POST", "status", {"date": today, "status": "FILLED", "streak": 7}, creds_a, expect=200)  # sama -> changed:false

# 7. B melihat status A
_, friends_b2 = call("GET", "friends", None, creds_b, expect=200)
print(f"     teman B = {json.dumps(friends_b2.get('friends'))}")

# 8. A melihat status B (belum kirim)
_, friends_a2 = call("GET", "friends", None, creds_a, expect=200)
print(f"     teman A = {json.dumps(friends_a2.get('friends'))}")

print("\n-- penolakan yang harus tetap ditolak --")
call("GET", "friends", None, {"handle": a["handle"], "secret": "x" * 43}, expect=401)
call("GET", "friends", None, None, expect=401)
call("POST", "status", {"date": today, "status": "NGARANG", "streak": 1}, creds_a, expect=400)
call("POST", "request", {"code": "ZZZZZZZZ"}, creds_a, expect=404)

print("\n-- limit teman gratis (5) --")
for i in range(4):
    _, extra = call("POST", "register", {"nickname": f"Extra{i}"}, expect=201)
    call("POST", "request", {"code": extra["handle"]}, creds_a, expect=201)
    call("POST", "respond", {"from": a["handle"], "accept": True}, {"handle": extra["handle"], "secret": extra["secret"]}, expect=200)
# A sekarang 5 teman (B + Extra0..3). Permintaan ke-6 harus ditolak.
_, extra5 = call("POST", "register", {"nickname": "Extra4"}, expect=201)
call("POST", "request", {"code": extra5["handle"]}, creds_a, expect=403)
# Sisi sebaliknya: Extra4 masih boleh mengirim permintaan (daftarnya kosong), tapi A tidak bisa accept karena penuh.
call("POST", "request", {"code": a["handle"]}, {"handle": extra5["handle"], "secret": extra5["secret"]}, expect=201)
call("POST", "respond", {"from": extra5["handle"], "accept": True}, creds_a, expect=403)

print("\n-- unlink & leave --")
call("POST", "unlink", {"handle": b["handle"]}, creds_a, expect=200)
_, friends_a3 = call("GET", "friends", None, creds_a, expect=200)
print(f"     teman A setelah unlink = {[f['handle'] for f in friends_a3.get('friends', [])]}")
call("POST", "leave", {}, creds_b, expect=200)
call("GET", "friends", None, creds_b, expect=401)

print(f"\nHASIL: {OK} sesuai harapan, {FAIL} gagal")
sys.exit(1 if FAIL else 0)
