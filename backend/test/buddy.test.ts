import { describe, expect, it } from "vitest";
import { bytesToBase64, signLicensePayload } from "../src/crypto/ed25519.js";
import { handleRequest } from "../src/router.js";
import { InMemoryKVStore } from "../src/storage/kv.js";
import type { Env, KVPutOptions, RuntimeDeps } from "../src/types.js";

class CountingKV extends InMemoryKVStore {
  puts: string[] = [];
  deletes: string[] = [];
  override async put(key: string, value: string, options?: KVPutOptions): Promise<void> {
    this.puts.push(key);
    return super.put(key, value, options);
  }
  override async delete(key: string): Promise<void> {
    this.deletes.push(key);
    return super.delete(key);
  }
}

async function licenseKeys() {
  const kp = (await crypto.subtle.generateKey({ name: "Ed25519" }, true, ["sign", "verify"])) as CryptoKeyPair;
  return {
    pkcs8: bytesToBase64(new Uint8Array((await crypto.subtle.exportKey("pkcs8", kp.privateKey)) as ArrayBuffer)),
    rawPublic: bytesToBase64(new Uint8Array((await crypto.subtle.exportKey("raw", kp.publicKey)) as ArrayBuffer)),
  };
}

interface Account {
  handle: string;
  secret: string;
}

function setup(env: Env = {}) {
  let nowMs = Date.parse("2026-12-09T08:00:00.000Z");
  const clock = { advance: (ms: number) => (nowMs += ms) };
  const kv = new CountingKV(() => nowMs);
  const deps: RuntimeDeps = { kv, now: () => nowMs };

  async function call(
    method: "GET" | "POST",
    path: string,
    opts: { account?: Account; body?: unknown; rawAuth?: string } = {},
  ): Promise<{ status: number; json: Record<string, any> }> {
    const headers: Record<string, string> = { "Content-Type": "application/json" };
    if (opts.rawAuth) {
      headers.Authorization = opts.rawAuth;
    } else if (opts.account) {
      headers.Authorization = `Buddy ${opts.account.handle}.${opts.account.secret}`;
    }
    const res = await handleRequest(
      new Request(`https://donate.test${path}`, {
        method,
        headers,
        ...(method === "POST" ? { body: JSON.stringify(opts.body ?? {}) } : {}),
      }),
      env,
      deps,
    );
    return { status: res.status, json: (await res.json()) as Record<string, any> };
  }

  async function register(nickname: string, licenseToken?: string): Promise<Account & { json: Record<string, any> }> {
    const res = await call("POST", "/api/buddy/register", {
      body: { nickname, ...(licenseToken ? { license_token: licenseToken } : {}) },
    });
    expect(res.status).toBe(201);
    return { handle: res.json.handle, secret: res.json.secret, json: res.json };
  }

  async function befriend(a: Account, b: Account) {
    expect((await call("POST", "/api/buddy/request", { account: b, body: { code: a.handle } })).status).toBe(201);
    const res = await call("POST", "/api/buddy/respond", { account: a, body: { from: b.handle, accept: true } });
    expect(res.status).toBe(200);
  }

  return { kv, clock, call, register, befriend };
}

describe("buddy registration and authentication", () => {
  it("registers with one KV write, stores only the secret hash and returns the secret once", async () => {
    const t = setup();
    const acc = await t.register("Rizki");

    expect(acc.handle).toMatch(/^[A-HJ-NP-Z2-9]{8}$/);
    expect(acc.secret).toMatch(/^[A-Za-z0-9_-]{43}$/);
    expect(acc.json).toMatchObject({ nickname: "Rizki", supporter: false, friend_limit: 5 });
    expect(t.kv.puts).toEqual([`buddy:id:${acc.handle}`]);

    const stored = JSON.parse((await t.kv.get(`buddy:id:${acc.handle}`))!) as Record<string, unknown>;
    expect(stored.secret_hash).toMatch(/^[0-9a-f]{64}$/);
    expect(JSON.stringify(stored)).not.toContain(acc.secret);
    expect(Object.keys(stored).sort()).toEqual(["created_at", "handle", "nickname", "secret_hash", "supporter"]);
  });

  it("rejects bad nicknames and missing or wrong credentials", async () => {
    const t = setup();
    for (const nickname of ["", "   ", "x".repeat(25), "<script>", "a\u0000b", 42]) {
      const res = await t.call("POST", "/api/buddy/register", { body: { nickname } });
      expect(res.status).toBe(400);
      expect(res.json.error).toBe("invalid_nickname");
    }

    // Whitespace, including newlines, is collapsed to single spaces.
    expect((await t.register("  Bad\n  name ")).json.nickname).toBe("Bad name");

    const acc = await t.register("Dina");
    expect((await t.call("GET", "/api/buddy/friends")).status).toBe(401);
    expect((await t.call("GET", "/api/buddy/friends", { rawAuth: "Bearer abc" })).status).toBe(401);
    const wrongSecret = { handle: acc.handle, secret: "A".repeat(43) };
    expect((await t.call("GET", "/api/buddy/friends", { account: wrongSecret })).status).toBe(401);
    const unknown = { handle: "ZZZZZZZZ", secret: acc.secret };
    expect((await t.call("GET", "/api/buddy/friends", { account: unknown })).status).toBe(401);
    expect((await t.call("GET", "/api/buddy/friends", { account: acc })).status).toBe(200);
  });

  it("enforces HTTP methods and unknown routes", async () => {
    const t = setup();
    expect((await t.call("GET", "/api/buddy/register")).status).toBe(405);
    expect((await t.call("POST", "/api/buddy/friends")).status).toBe(405);
    expect((await t.call("GET", "/api/buddy/nope")).status).toBe(404);
  });
});

describe("mutual opt-in friend linking", () => {
  it("requires the other side to accept before anyone can read a status", async () => {
    const t = setup();
    const alice = await t.register("Alice");
    const bob = await t.register("Bob");

    await t.call("POST", "/api/buddy/status", {
      account: alice,
      body: { date: "2026-12-09", status: "FILLED", streak: 7 },
    });

    // Bob sends a request using Alice's invite code written in a human format.
    const code = `mn-${alice.handle.slice(0, 4)}-${alice.handle.slice(4).toLowerCase()}`;
    const sent = await t.call("POST", "/api/buddy/request", { account: bob, body: { code } });
    expect(sent.status).toBe(201);

    // Pending: Bob still sees nothing of Alice, Alice sees the request.
    expect((await t.call("GET", "/api/buddy/friends", { account: bob })).json.friends).toEqual([]);
    const aliceView = await t.call("GET", "/api/buddy/friends", { account: alice });
    expect(aliceView.json.pending_in).toEqual([
      { from: bob.handle, nickname: "Bob", at: "2026-12-09T08:00:00.000Z" },
    ]);

    const accepted = await t.call("POST", "/api/buddy/respond", {
      account: alice,
      body: { from: bob.handle, accept: true },
    });
    expect(accepted.json).toMatchObject({ accepted: true, friend: { handle: bob.handle, nickname: "Bob" } });

    const bobView = await t.call("GET", "/api/buddy/friends", { account: bob });
    expect(bobView.json.friends).toEqual([
      {
        handle: alice.handle,
        nickname: "Alice",
        status: { date: "2026-12-09", status: "FILLED", streak: 7, updated_at: "2026-12-09T08:00:00.000Z" },
      },
    ]);
    const aliceAfter = await t.call("GET", "/api/buddy/friends", { account: alice });
    expect(aliceAfter.json.friends.map((f: any) => f.handle)).toEqual([bob.handle]);
    expect(aliceAfter.json.pending_in).toEqual([]);
  });

  it("never leaks the status of someone who is not linked", async () => {
    const t = setup();
    const alice = await t.register("Alice");
    const mallory = await t.register("Mallory");
    await t.call("POST", "/api/buddy/status", {
      account: alice,
      body: { date: "2026-12-09", status: "NOT_FILLED", streak: 1 },
    });

    const view = await t.call("GET", "/api/buddy/friends", { account: mallory });
    expect(JSON.stringify(view.json)).not.toContain(alice.handle);
    expect(view.json.friends).toEqual([]);
  });

  it("supports declining, duplicates, self requests, unknown codes and reverse requests", async () => {
    const t = setup();
    const a = await t.register("A");
    const b = await t.register("B");

    expect((await t.call("POST", "/api/buddy/request", { account: a, body: { code: a.handle } })).json.error).toBe("self_request");
    expect((await t.call("POST", "/api/buddy/request", { account: a, body: { code: "ZZZZZZZZ" } })).status).toBe(404);
    expect((await t.call("POST", "/api/buddy/request", { account: a, body: { code: "short" } })).json.error).toBe("invalid_code");

    expect((await t.call("POST", "/api/buddy/request", { account: b, body: { code: a.handle } })).status).toBe(201);
    expect((await t.call("POST", "/api/buddy/request", { account: b, body: { code: a.handle } })).json.error).toBe("already_requested");
    // A reverse request while one is pending asks the user to accept instead of creating a second link path.
    expect((await t.call("POST", "/api/buddy/request", { account: a, body: { code: b.handle } })).json.error).toBe("incoming_request_exists");

    const declined = await t.call("POST", "/api/buddy/respond", { account: a, body: { from: b.handle, accept: false } });
    expect(declined.json).toMatchObject({ accepted: false });
    expect((await t.call("GET", "/api/buddy/friends", { account: a })).json.pending_in).toEqual([]);
    expect((await t.call("POST", "/api/buddy/respond", { account: a, body: { from: b.handle, accept: true } })).status).toBe(404);

    await t.befriend(a, b);
    expect((await t.call("POST", "/api/buddy/request", { account: b, body: { code: a.handle } })).json.error).toBe("already_friends");
  });

  it("expires pending requests after 7 days", async () => {
    const t = setup();
    const a = await t.register("A");
    const b = await t.register("B");
    await t.call("POST", "/api/buddy/request", { account: b, body: { code: a.handle } });

    t.clock.advance(7 * 24 * 3600 * 1000 + 1000);
    expect((await t.call("GET", "/api/buddy/friends", { account: a })).json.pending_in).toEqual([]);
    // The stored record is stale too: accepting it must fail, not quietly create a friendship.
    const late = await t.call("POST", "/api/buddy/respond", { account: a, body: { from: b.handle, accept: true } });
    expect(late.status).toBe(404);
    expect(late.json.error).toBe("request_not_found");
    expect((await t.call("GET", "/api/buddy/friends", { account: b })).json.friends).toEqual([]);

    // A fresh request can be sent again after the old one expired.
    expect((await t.call("POST", "/api/buddy/request", { account: b, body: { code: a.handle } })).status).toBe(201);
    expect((await t.call("POST", "/api/buddy/respond", { account: a, body: { from: b.handle, accept: true } })).status).toBe(200);
  });

  it("unlink removes both sides and leave erases the account and every link", async () => {
    const t = setup();
    const a = await t.register("A");
    const b = await t.register("B");
    const c = await t.register("C");
    await t.befriend(a, b);
    await t.befriend(a, c);

    expect((await t.call("POST", "/api/buddy/unlink", { account: b, body: { handle: a.handle } })).status).toBe(200);
    expect((await t.call("GET", "/api/buddy/friends", { account: a })).json.friends.map((f: any) => f.handle)).toEqual([c.handle]);
    expect((await t.call("GET", "/api/buddy/friends", { account: b })).json.friends).toEqual([]);

    expect((await t.call("POST", "/api/buddy/leave", { account: a })).status).toBe(200);
    expect((await t.call("GET", "/api/buddy/friends", { account: a })).status).toBe(401);
    expect((await t.call("GET", "/api/buddy/friends", { account: c })).json.friends).toEqual([]);
    expect(await t.kv.get(`buddy:id:${a.handle}`)).toBeNull();
    expect(await t.kv.get(`buddy:net:${a.handle}`)).toBeNull();
  });
});

describe("friend cap and supporters", () => {
  it("caps free users at 5 friends on both lists", async () => {
    const t = setup();
    const owner = await t.register("Owner");
    for (let i = 0; i < 5; i += 1) {
      await t.befriend(owner, await t.register(`Friend ${i}`));
    }

    const sixth = await t.register("Sixth");
    // Sixth can still send a request: the owner's list is checked when the owner accepts.
    expect((await t.call("POST", "/api/buddy/request", { account: sixth, body: { code: owner.handle } })).status).toBe(201);
    const blocked = await t.call("POST", "/api/buddy/respond", { account: owner, body: { from: sixth.handle, accept: true } });
    expect(blocked.status).toBe(403);
    expect(blocked.json.error).toBe("friend_limit_reached");

    // The owner cannot send a sixth request either.
    const another = await t.register("Another");
    const outgoing = await t.call("POST", "/api/buddy/request", { account: owner, body: { code: another.handle } });
    expect(outgoing.status).toBe(403);
  });

  it("checks the requester's cap when a supporter accepts", async () => {
    const keys = await licenseKeys();
    const t = setup({ ED25519_PUBLIC_KEY: keys.rawPublic });
    const token = await signLicensePayload(
      { user_hash: "a".repeat(64), tier: "esteh_5k", unlocked_themes: ["pixel_cat"], issued_at: "2026-12-09T00:00:00.000Z" },
      keys.pkcs8,
    );
    const supporter = await t.register("Pro", token);
    expect(supporter.json).toMatchObject({ supporter: true, friend_limit: 200 });

    const fullFree = await t.register("Full");
    for (let i = 0; i < 5; i += 1) {
      await t.befriend(fullFree, await t.register(`F${i}`));
    }
    await t.call("POST", "/api/buddy/request", { account: fullFree, body: { code: supporter.handle } }).then((r) => {
      expect(r.status).toBe(403);
    });
    const fresh = await t.register("Fresh");
    await t.call("POST", "/api/buddy/request", { account: fresh, body: { code: supporter.handle } });
    expect((await t.call("POST", "/api/buddy/respond", { account: supporter, body: { from: fresh.handle, accept: true } })).status).toBe(200);
  });

  it("lets a supporter go past 5 friends, and keeps legacy tiers valid", async () => {
    const keys = await licenseKeys();
    const t = setup({ ED25519_PUBLIC_KEY: keys.rawPublic });
    const token = await signLicensePayload(
      { user_hash: "b".repeat(64), tier: "paket_25k", unlocked_themes: ["pixel_cat"], issued_at: "2026-12-09T00:00:00.000Z" },
      keys.pkcs8,
    );
    const pro = await t.register("Pro", token);
    for (let i = 0; i < 7; i += 1) {
      await t.befriend(pro, await t.register(`P${i}`));
    }
    expect((await t.call("GET", "/api/buddy/friends", { account: pro })).json.friends).toHaveLength(7);
  });

  it("caps supporters at 200 friends, on both lists", async () => {
    const keys = await licenseKeys();
    const t = setup({ ED25519_PUBLIC_KEY: keys.rawPublic });
    const token = await signLicensePayload(
      { user_hash: "d".repeat(64), tier: "esteh_5k", unlocked_themes: ["pixel_cat"], issued_at: "2026-12-09T00:00:00.000Z" },
      keys.pkcs8,
    );
    const pro = await t.register("Pro", token);
    expect(pro.json.friend_limit).toBe(200);
    for (let i = 0; i < 200; i += 1) {
      await t.befriend(pro, await t.register(`P${i}`));
    }
    expect((await t.call("GET", "/api/buddy/friends", { account: pro })).json.friends).toHaveLength(200);

    // A full supporter can no longer accept, and can no longer send a request either.
    const extra = await t.register("Extra");
    expect((await t.call("POST", "/api/buddy/request", { account: extra, body: { code: pro.handle } })).status).toBe(201);
    const accept = await t.call("POST", "/api/buddy/respond", { account: pro, body: { from: extra.handle, accept: true } });
    expect(accept.status).toBe(403);
    expect(accept.json.error).toBe("friend_limit_reached");
    const another = await t.register("Another");
    const outgoing = await t.call("POST", "/api/buddy/request", { account: pro, body: { code: another.handle } });
    expect(outgoing.status).toBe(403);
    expect(outgoing.json.error).toBe("friend_limit_reached");
  });

  it("fails closed to the free cap when the public key var is missing or the token is invalid", async () => {
    const keys = await licenseKeys();
    const token = await signLicensePayload(
      { user_hash: "c".repeat(64), tier: "kopi_10k", unlocked_themes: ["pixel_cat"], issued_at: "2026-12-09T00:00:00.000Z" },
      keys.pkcs8,
    );

    const noKey = setup({});
    expect((await noKey.register("A", token)).json.supporter).toBe(false);

    const withKey = setup({ ED25519_PUBLIC_KEY: keys.rawPublic });
    expect((await withKey.register("B", "not.a-token")).json.supporter).toBe(false);
    const tampered = `${token.slice(0, -4)}AAAA`;
    expect((await withKey.register("C", tampered)).json.supporter).toBe(false);

    const acc = await withKey.register("D");
    const upgrade = await withKey.call("POST", "/api/buddy/profile", { account: acc, body: { license_token: token } });
    expect(upgrade.json).toMatchObject({ supporter: true, friend_limit: 200 });
    const bad = await withKey.call("POST", "/api/buddy/profile", { account: acc, body: { license_token: "x.y" } });
    expect(bad.status).toBe(400);
    expect(bad.json.error).toBe("invalid_license");
  });
});

describe("status heartbeat and KV write budget", () => {
  it("validates the payload and writes only when the status changed", async () => {
    const t = setup();
    const a = await t.register("A");
    const base = { date: "2026-12-09", status: "NOT_FILLED", streak: 3 };

    for (const bad of [
      { ...base, date: "09-12-2026" },
      { ...base, date: "2026-13-45" },
      { ...base, status: "DONE" },
      { ...base, streak: -1 },
      { ...base, streak: 1.5 },
      { ...base, streak: "3" },
    ]) {
      expect((await t.call("POST", "/api/buddy/status", { account: a, body: bad })).status).toBe(400);
    }

    const putsBefore = t.kv.puts.length;
    expect((await t.call("POST", "/api/buddy/status", { account: a, body: base })).json).toEqual({ ok: true, changed: true });
    expect(t.kv.puts.length).toBe(putsBefore + 1);

    expect((await t.call("POST", "/api/buddy/status", { account: a, body: base })).json).toEqual({ ok: true, changed: false });
    expect(t.kv.puts.length).toBe(putsBefore + 1);

    const changed = { ...base, status: "FILLED", streak: 4 };
    expect((await t.call("POST", "/api/buddy/status", { account: a, body: changed })).json.changed).toBe(true);
    expect(t.kv.puts.length).toBe(putsBefore + 2);
  });

  it("expires a status that is not refreshed within 48 hours", async () => {
    const t = setup();
    const a = await t.register("A");
    const b = await t.register("B");
    await t.befriend(a, b);
    await t.call("POST", "/api/buddy/status", { account: a, body: { date: "2026-12-09", status: "FILLED", streak: 2 } });
    expect((await t.call("GET", "/api/buddy/friends", { account: b })).json.friends[0].status).not.toBeNull();

    t.clock.advance(48 * 3600 * 1000 + 1000);
    expect((await t.call("GET", "/api/buddy/friends", { account: b })).json.friends[0].status).toBeNull();
  });

  it("spends 1 write per registration, 1 per request, 2 per accept and none on reads", async () => {
    const t = setup();
    const a = await t.register("A");
    const b = await t.register("B");
    expect(t.kv.puts).toHaveLength(2);

    await t.call("POST", "/api/buddy/request", { account: b, body: { code: a.handle } });
    expect(t.kv.puts).toHaveLength(3);
    await t.call("POST", "/api/buddy/respond", { account: a, body: { from: b.handle, accept: true } });
    expect(t.kv.puts).toHaveLength(5);

    await t.call("GET", "/api/buddy/friends", { account: a });
    await t.call("GET", "/api/buddy/friends", { account: b });
    expect(t.kv.puts).toHaveLength(5);
    expect(t.kv.deletes).toHaveLength(0);
  });

  it("stores no Monev identifiers: only nickname, status, streak and date", async () => {
    const t = setup();
    const a = await t.register("Alice");
    await t.call("POST", "/api/buddy/status", { account: a, body: { date: "2026-12-09", status: "HOLIDAY", streak: 9 } });
    const dump = [...t.kv.keys()].map((k) => k).join("\n");
    expect(dump).not.toMatch(/user_hash|participant|email/);
    const status = JSON.parse((await t.kv.get(`buddy:st:${a.handle}`))!) as Record<string, unknown>;
    expect(Object.keys(status).sort()).toEqual(["date", "status", "streak", "updated_at"]);
  });
});
