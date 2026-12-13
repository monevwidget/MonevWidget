import { describe, expect, it } from "vitest";
import { bytesToBase64, signLicensePayload } from "../src/crypto/ed25519.js";
import { handleRequest } from "../src/router.js";
import { InMemoryKVStore } from "../src/storage/kv.js";
import type { Env, RuntimeDeps } from "../src/types.js";
import { createTestBuddyDb } from "./helpers/sqliteD1.js";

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
  const kv = new InMemoryKVStore(() => nowMs);
  const buddyDb = createTestBuddyDb();
  const deps: RuntimeDeps = { kv, buddyDb, now: () => nowMs };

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

  async function register(
    nickname: string,
    opts: { licenseToken?: string; themeId?: string } = {},
  ): Promise<Account & { json: Record<string, any> }> {
    const res = await call("POST", "/api/buddy/register", {
      body: {
        nickname,
        ...(opts.licenseToken ? { license_token: opts.licenseToken } : {}),
        ...(opts.themeId ? { theme_id: opts.themeId } : {}),
      },
    });
    expect(res.status).toBe(201);
    return { handle: res.json.handle, secret: res.json.secret, json: res.json };
  }

  return { kv, buddyDb, clock, call, register };
}

describe("buddy D1 registration, auth and retired legacy routes", () => {
  it("registers in D1 storing only the secret hash, defaults theme_id, and authenticates credentials", async () => {
    const t = setup();
    const acc = await t.register("Rizki", { themeId: "moci" });

    expect(acc.handle).toMatch(/^[A-HJ-NP-Z2-9]{8}$/);
    expect(acc.secret).toMatch(/^[A-Za-z0-9_-]{43}$/);
    expect(acc.json).toMatchObject({
      nickname: "Rizki",
      supporter: false,
      theme_id: "default_cat",
      friend_limit: 5,
      max_owned_groups: 1,
    });

    const row = t.buddyDb.sqlite.prepare("SELECT * FROM buddies WHERE handle = ?").get(acc.handle)!;
    expect(String(row.secret_hash)).toMatch(/^[0-9a-f]{64}$/);
    expect(JSON.stringify(row)).not.toContain(acc.secret);
    expect(row.theme_id).toBe("default_cat");

    expect((await t.call("GET", "/api/buddy/groups")).status).toBe(401);
    expect((await t.call("GET", "/api/buddy/groups", { rawAuth: "Bearer abc" })).status).toBe(401);
    expect(
      (await t.call("GET", "/api/buddy/groups", { account: { handle: acc.handle, secret: "A".repeat(43) } })).status,
    ).toBe(401);
    expect((await t.call("GET", "/api/buddy/groups", { account: acc })).status).toBe(200);
  });

  it("rejects bad nicknames, enforces HTTP methods and returns 410 on retired pairwise routes", async () => {
    const t = setup();
    for (const nickname of ["", "   ", "x".repeat(25), "<script>", "a\u0000b", 42]) {
      const res = await t.call("POST", "/api/buddy/register", { body: { nickname } });
      expect(res.status).toBe(400);
      expect(res.json.error).toBe("invalid_nickname");
    }

    expect((await t.call("GET", "/api/buddy/register")).status).toBe(405);
    expect((await t.call("POST", "/api/buddy/groups")).status).toBe(405);
    expect((await t.call("GET", "/api/buddy/nope")).status).toBe(404);

    for (const oldPath of ["/api/buddy/friends", "/api/buddy/request", "/api/buddy/respond", "/api/buddy/unlink"]) {
      const res = await t.call("POST", oldPath);
      expect(res.status).toBe(410);
      expect(res.json.error).toBe("legacy_friends_retired");
    }
  });
});

describe("D1 groups: join by code, capacity, rotation, leave, and 2-query reads", () => {
  it("allows joining immediately with GR-XXXX-YYYY code and fetches members in two D1 queries", async () => {
    const t = setup();
    const alice = await t.register("Alice");
    const bob = await t.register("Bob");

    const created = await t.call("POST", "/api/buddy/groups/create", {
      account: alice,
      body: { name: "Magang Batch 4" },
    });
    expect(created.status).toBe(201);
    const groupId = created.json.group.group_id as string;
    expect(groupId).toMatch(/^[A-HJ-NP-Z2-9]{8}$/);
    expect(created.json.group.seat_limit).toBe(5);

    await t.call("POST", "/api/buddy/status", {
      account: alice,
      body: { date: "2026-12-09", status: "FILLED", streak: 7 },
    });

    const formatted = `gr-${groupId.slice(0, 4)}-${groupId.slice(4).toLowerCase()}`;
    t.clock.advance(1000);
    const joined = await t.call("POST", "/api/buddy/groups/join", {
      account: bob,
      body: { code: formatted },
    });
    expect(joined.status).toBe(200);
    expect(joined.json).toEqual({ ok: true, group_id: groupId });

    // Re-joining same group returns 409; unknown code returns 404.
    expect((await t.call("POST", "/api/buddy/groups/join", { account: bob, body: { code: groupId } })).status).toBe(409);
    expect((await t.call("POST", "/api/buddy/groups/join", { account: bob, body: { code: "ZZZZZZZZ" } })).status).toBe(
      404,
    );

    t.buddyDb.resetCounts();
    const bobView = await t.call("GET", "/api/buddy/groups", { account: bob });
    expect(bobView.status).toBe(200);
    // Auth uses 1 D1 query, then group list + batch member JOIN use 2 D1 queries.
    expect(t.buddyDb.queryCount).toBeLessThanOrEqual(3);
    expect(bobView.json.groups).toHaveLength(1);
    expect(bobView.json.groups[0].members).toEqual([
      {
        handle: alice.handle,
        nickname: "Alice",
        theme_id: "default_cat",
        status: { date: "2026-12-09", status: "FILLED", streak: 7, updated_at: "2026-12-09T08:00:00.000Z" },
      },
      {
        handle: bob.handle,
        nickname: "Bob",
        theme_id: "default_cat",
        status: null,
      },
    ]);
  });

  it("caps free group at 5 seats and supporter group at 200 seats, and upgrades owned group on license activation", async () => {
    const keys = await licenseKeys();
    const t = setup({ ED25519_PUBLIC_KEY: keys.rawPublic });
    const owner = await t.register("Owner");

    const created = await t.call("POST", "/api/buddy/groups/create", {
      account: owner,
      body: { name: "Tim Kecil" },
    });
    const groupId = created.json.group.group_id as string;

    // Free user can own at most 1 group.
    const secondFreeGroup = await t.call("POST", "/api/buddy/groups/create", {
      account: owner,
      body: { name: "Grup Kedua" },
    });
    expect(secondFreeGroup.status).toBe(403);
    expect(secondFreeGroup.json.error).toBe("group_limit_reached");

    // 4 peers join cleanly (total 5 including owner); 6th is rejected as group_full.
    for (let i = 1; i <= 4; i += 1) {
      const m = await t.register(`M${i}`);
      expect((await t.call("POST", "/api/buddy/groups/join", { account: m, body: { code: groupId } })).status).toBe(200);
    }
    const sixth = await t.register("Sixth");
    const blocked = await t.call("POST", "/api/buddy/groups/join", { account: sixth, body: { code: groupId } });
    expect(blocked.status).toBe(403);
    expect(blocked.json.error).toBe("group_full");

    // Owner presents a v1 supporter license: existing group expands to 200 seats, sixth can join, and owner can create up to 5 groups.
    const token = await signLicensePayload(
      { user_hash: "h".repeat(64), tier: "kopi_10k", unlocked_themes: ["moci"], issued_at: "2026-12-09T00:00:00Z" },
      keys.pkcs8,
    );
    const upgraded = await t.call("POST", "/api/buddy/profile", {
      account: owner,
      body: { license_token: token, theme_id: "moci" },
    });
    expect(upgraded.status).toBe(200);
    expect(upgraded.json).toMatchObject({ supporter: true, theme_id: "moci", friend_limit: 200, max_owned_groups: 5 });

    expect((await t.call("POST", "/api/buddy/groups/join", { account: sixth, body: { code: groupId } })).status).toBe(
      200,
    );
    const secondProGroup = await t.call("POST", "/api/buddy/groups/create", {
      account: owner,
      body: { name: "Grup Kedua" },
    });
    expect(secondProGroup.status).toBe(201);
    expect(secondProGroup.json.group.seat_limit).toBe(200);
  });

  it("rotates group code keeping members and transfers or deletes groups when owner leaves", async () => {
    const t = setup();
    const owner = await t.register("Owner");
    const member = await t.register("Member");

    const created = await t.call("POST", "/api/buddy/groups/create", {
      account: owner,
      body: { name: "Tim A" },
    });
    const oldCode = created.json.group.group_id as string;
    await t.call("POST", "/api/buddy/groups/join", { account: member, body: { code: oldCode } });

    // Non-owner cannot rotate.
    expect(
      (await t.call("POST", "/api/buddy/groups/rotate", { account: member, body: { group_id: oldCode } })).status,
    ).toBe(403);

    const rotated = await t.call("POST", "/api/buddy/groups/rotate", {
      account: owner,
      body: { group_id: oldCode },
    });
    expect(rotated.status).toBe(200);
    const newCode = rotated.json.group_id as string;
    expect(newCode).not.toBe(oldCode);

    // Old code stops working for new joiners, while existing member stays in the rotated group.
    const stranger = await t.register("Stranger");
    expect((await t.call("POST", "/api/buddy/groups/join", { account: stranger, body: { code: oldCode } })).status).toBe(
      404,
    );
    const memberGroups = await t.call("GET", "/api/buddy/groups", { account: member });
    expect(memberGroups.json.groups[0].group_id).toBe(newCode);

    // Owner leaves: member becomes owner cleanly.
    expect((await t.call("POST", "/api/buddy/groups/leave", { account: owner, body: { group_id: newCode } })).status).toBe(
      200,
    );
    const afterOwnerLeft = await t.call("GET", "/api/buddy/groups", { account: member });
    expect(afterOwnerLeft.json.groups[0].owner_handle).toBe(member.handle);
    expect(afterOwnerLeft.json.groups[0].members.map((m: any) => m.handle)).toEqual([member.handle]);

    // Last member leaves: group row is deleted cleanly.
    expect(
      (await t.call("POST", "/api/buddy/groups/leave", { account: member, body: { group_id: newCode } })).status,
    ).toBe(200);
    expect(t.buddyDb.sqlite.prepare("SELECT COUNT(*) AS cnt FROM groups WHERE group_id = ?").get(newCode)?.cnt).toBe(0);
  });
});

describe("status reporting, theme_id spoofing clamp and 48h TTL", () => {
  it("clamps paid theme_id for free users, trusts verified supporters, skips redundant writes and expires after 48h", async () => {
    const keys = await licenseKeys();
    const t = setup({ ED25519_PUBLIC_KEY: keys.rawPublic });
    const free = await t.register("Free");
    const token = await signLicensePayload(
      { user_hash: "z".repeat(64), tier: "kopi_10k", unlocked_themes: ["cimol"], issued_at: "2026-12-09T00:00:00Z" },
      keys.pkcs8,
    );
    const pro = await t.register("Pro", { licenseToken: token, themeId: "cimol" });

    // Free user attempting to send theme_id: "moci" is clamped to "default_cat".
    const freePush = await t.call("POST", "/api/buddy/status", {
      account: free,
      body: { date: "2026-12-09", status: "NOT_FILLED", streak: 0, theme_id: "moci" },
    });
    expect(freePush.status).toBe(200);
    expect(freePush.json).toEqual({ ok: true, changed: true, theme_id: "default_cat" });

    const proPush1 = await t.call("POST", "/api/buddy/status", {
      account: pro,
      body: { date: "2026-12-09", status: "FILLED", streak: 5, theme_id: "bejo" },
    });
    expect(proPush1.json).toEqual({ ok: true, changed: true, theme_id: "bejo" });

    // Identical push is a no-op write.
    const proPush2 = await t.call("POST", "/api/buddy/status", {
      account: pro,
      body: { date: "2026-12-09", status: "FILLED", streak: 5, theme_id: "bejo" },
    });
    expect(proPush2.json).toEqual({ ok: true, changed: false, theme_id: "bejo" });

    // Put both in a group to verify rendered avatars and 48h expiry.
    const g = await t.call("POST", "/api/buddy/groups/create", { account: pro, body: { name: "Kelas" } });
    await t.call("POST", "/api/buddy/groups/join", { account: free, body: { code: g.json.group.group_id } });

    const beforeExpiry = await t.call("GET", "/api/buddy/groups", { account: free });
    const proMember = beforeExpiry.json.groups[0].members.find((m: any) => m.handle === pro.handle);
    const freeMember = beforeExpiry.json.groups[0].members.find((m: any) => m.handle === free.handle);
    expect(proMember.theme_id).toBe("bejo");
    expect(proMember.status?.status).toBe("FILLED");
    expect(freeMember.theme_id).toBe("default_cat");

    // Advance 49 hours: status expires to null (stale FILLED never lingers).
    t.clock.advance(49 * 3600 * 1000);
    const afterExpiry = await t.call("GET", "/api/buddy/groups", { account: free });
    const expiredPro = afterExpiry.json.groups[0].members.find((m: any) => m.handle === pro.handle);
    expect(expiredPro.status).toBeNull();
    // Leaving account deletes user cleanly from group.
    expect((await t.call("POST", "/api/buddy/leave", { account: pro })).status).toBe(200);
    const afterDelete = await t.call("GET", "/api/buddy/groups", { account: free });
    expect(afterDelete.json.groups[0].owner_handle).toBe(free.handle);
    expect(afterDelete.json.groups[0].members.map((m: any) => m.handle)).toEqual([free.handle]);
  });
});
