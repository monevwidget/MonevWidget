import { generateKeyPairSync, randomBytes, sign as nodeSign, verify as nodeVerify, type KeyObject } from "node:crypto";
import { describe, expect, it, vi } from "vitest";
import {
  DEVICE_PROOF_CONTEXT,
  deviceProofMessage,
  normalizeDeviceKey,
  parseProofTimestamp,
  verifyDeviceProof,
} from "../src/crypto/deviceKey.js";
import { verifyLicenseToken } from "../src/crypto/ed25519.js";
import { handleRequest } from "../src/router.js";
import { InMemoryKVStore } from "../src/storage/kv.js";
import { createTestBuddyDb } from "./helpers/sqliteD1.js";
import type { Env, KVPutOptions, LicensePayload, LicensePayloadV2, RateLimiter, RuntimeDeps } from "../src/types.js";

const TIER = "kopi_10k";
const AMOUNT = 10000;
const HASH = "a".repeat(64);
const DAY_MS = 86_400_000;
const T0 = Date.parse("2026-12-12T08:00:00.000Z");
/** Transaction ids must be 8-128 safe characters, as /api/donate/status requires. */
const TX1 = "tx-uuid-000001";

class CountingKV extends InMemoryKVStore {
  puts: string[] = [];
  override async put(key: string, value: string, options?: KVPutOptions): Promise<void> {
    this.puts.push(key);
    return super.put(key, value, options);
  }
}

/** Counts per key like the real binding does. */
class FakeLimiter implements RateLimiter {
  private readonly counts = new Map<string, number>();
  constructor(private readonly capacity: number) {}
  async limit(options: { key: string }): Promise<{ success: boolean }> {
    const next = (this.counts.get(options.key) ?? 0) + 1;
    this.counts.set(options.key, next);
    return { success: next <= this.capacity };
  }
}

async function licenseKeys() {
  const kp = (await crypto.subtle.generateKey({ name: "Ed25519" }, true, ["sign", "verify"])) as CryptoKeyPair;
  const toB64 = async (format: "pkcs8" | "raw", key: CryptoKey) =>
    Buffer.from(new Uint8Array((await crypto.subtle.exportKey(format, key)) as ArrayBuffer)).toString("base64");
  return { pkcs8: await toB64("pkcs8", kp.privateKey), rawPublic: await toB64("raw", kp.publicKey) };
}

interface Device {
  privateKey: KeyObject;
  /** Node's view of the public key, used only for the cross-check against its own signature reader. */
  nodePublic: KeyObject;
  /** base64url `x || y`, the form the app sends. */
  publicKey: string;
}

function makeDevice(): Device {
  const { privateKey, publicKey } = generateKeyPairSync("ec", { namedCurve: "P-256" });
  // Same bytes the app sends: the X.509 public key is SPKI header (26 bytes), 0x04, X (32), Y (32).
  const spki = publicKey.export({ format: "der", type: "spki" }) as Buffer;
  expect(spki.length).toBe(91);
  expect(spki[26]).toBe(0x04);
  return { privateKey, nodePublic: publicKey, publicKey: spki.subarray(27).toString("base64url") };
}

function integerToBytes32(input: Buffer): Buffer {
  let start = 0;
  while (start < input.length - 1 && input[start] === 0) {
    start += 1;
  }
  const out = Buffer.alloc(32);
  input.copy(out, 32 - (input.length - start), start);
  return out;
}

/**
 * The conversion the app does before sending: Android Keystore signs in DER, the Worker wants `r || s`.
 * Parsed here with the same fixed layout the Kotlin reads.
 */
function derToP1363(der: Buffer): Buffer {
  expect(der[0]).toBe(0x30);
  let offset = 2;
  expect(der[offset]).toBe(0x02);
  const rLength = der[offset + 1]!;
  const r = der.subarray(offset + 2, offset + 2 + rLength);
  offset = offset + 2 + rLength;
  expect(der[offset]).toBe(0x02);
  const sLength = der[offset + 1]!;
  const s = der.subarray(offset + 2, offset + 2 + sLength);
  expect(offset + 2 + sLength).toBe(der.length);
  return Buffer.concat([integerToBytes32(r), integerToBytes32(s)]);
}

function prove(device: Device, message: string): string {
  return derToP1363(nodeSign("sha256", Buffer.from(message, "utf8"), device.privateKey)).toString("base64url");
}

function decode(token: string) {
  return JSON.parse(Buffer.from(token.split(".")[0]!, "base64url").toString("utf8")) as LicensePayload & Record<string, unknown>;
}

async function setup(extraEnv: Record<string, string> = {}, limiters: { ip?: RateLimiter; global?: RateLimiter } = {}) {
  const keys = await licenseKeys();
  let nowMs = T0;
  let txSeq = 0;
  const kv = new CountingKV(() => nowMs);
  const buddyDb = createTestBuddyDb();
  /** What Mayar would answer for each of its transaction ids. */
  const mayar = new Map<string, { status: string; amount: number }>();

  const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    if ((init?.method ?? "GET") === "GET") {
      const mayarTx = String(input).split("/").pop()!;
      return new Response(
        JSON.stringify({ statusCode: 200, messages: "success", data: { id: mayarTx, ...mayar.get(mayarTx) } }),
        { status: 200, headers: { "Content-Type": "application/json" } },
      );
    }
    txSeq += 1;
    const mayarTx = `mayar-tx-${txSeq}`;
    const body = JSON.parse(String(init?.body)) as { amount: number };
    mayar.set(mayarTx, { status: "unpaid", amount: body.amount });
    return new Response(
      JSON.stringify({
        statusCode: 200,
        messages: "success",
        data: {
          id: `mayar-inv-${txSeq}`,
          transactionId: mayarTx,
          link: `https://sandbox.mayar.id/invoices/${txSeq}`,
          qrisPayload: "00020101021226610014COM.MAYAR.WWW...",
          qrisImageUrl: `https://media.mayar.id/qr/${txSeq}.png`,
          expiredAt: nowMs + 3600 * 1000,
        },
      }),
      { status: 200, headers: { "Content-Type": "application/json" } },
    );
  });

  const env: Env = {
    MAYAR_API_BASE: "https://api.mayar.io/hl/v2",
    MAYAR_API_KEY: "test-mayar-key",
    ED25519_PRIVATE_KEY: keys.pkcs8,
    ED25519_PUBLIC_KEY: keys.rawPublic,
    ...extraEnv,
  };
  const deps: RuntimeDeps = {
    kv,
    buddyDb,
    fetchImpl: fetchMock as unknown as typeof fetch,
    now: () => nowMs,
    uuid: () => `tx-uuid-${String(txSeq + 1).padStart(6, "0")}`,
    ipRateLimiter: limiters.ip,
    globalRateLimiter: limiters.global,
  };

  async function call(method: "GET" | "POST", path: string, body?: unknown) {
    const res = await handleRequest(
      new Request(`https://donate.test${path}`, {
        method,
        headers: { "Content-Type": "application/json", "CF-Connecting-IP": "203.0.113.7" },
        ...(method === "POST" ? { body: JSON.stringify(body ?? {}) } : {}),
      }),
      env,
      deps,
    );
    return { status: res.status, json: (await res.json()) as Record<string, any> };
  }

  interface Order {
    transaction_id: string;
    mayar_transaction_id: string;
    reused: boolean;
  }

  const create = async (userHash = HASH, device: Device | null = null): Promise<Order> => {
    const res = await call("POST", "/api/donate/create", {
      user_hash: userHash.toLowerCase(),
      tier: TIER,
      ...(device ? { device_key: device.publicKey } : {}),
    });
    // 201 for a new invoice, 200 when the live one is handed back.
    if (res.status !== 201 && res.status !== 200) {
      throw new Error(`create failed: ${res.status} ${JSON.stringify(res.json)}`);
    }
    return res.json as Order;
  };

  /** Mayar reports the invoice paid and the app's status poll settles it. */
  const pay = async (order: Order) => {
    mayar.set(order.mayar_transaction_id, { status: "paid", amount: AMOUNT });
    const res = await call("GET", `/api/donate/status?tx=${order.transaction_id}`);
    expect(res.status).toBe(200);
    expect(res.json.status).toBe("PAID");
    return res.json.license_token as string;
  };

  /** A paid license in one step; without a device it is the v1 license older apps receive. */
  const donate = async (device: Device | null, userHash = HASH) => pay(await create(userHash, device));

  const stored = async (transactionId: string) =>
    JSON.parse((await kv.get(`tx:${transactionId}`)) ?? "null") as Record<string, any> | null;

  /** What the app sends: the token, the clock and a signature by the device key over both. */
  const refresh = (token: string, device: Device) => {
    const ts = nowMs;
    return call("POST", "/api/license/refresh", {
      license_token: token,
      ts,
      sig: prove(device, deviceProofMessage("refresh", decode(token).tx as string, String(ts))),
    });
  };

  const restore = (reference: string, userHash: string, device: Device) =>
    call("POST", "/api/license/restore", {
      reference,
      user_hash: userHash.toLowerCase(),
      device_key: device.publicKey,
      ts: nowMs,
      sig: prove(device, deviceProofMessage("restore", reference, String(nowMs))),
    });

  const advance = (ms: number) => {
    nowMs += ms;
  };
  return { call, create, pay, donate, stored, refresh, restore, kv, buddyDb, fetchMock, keys, advance, now: () => nowMs };
}

describe("device keys and proofs", () => {
  it("reads a signature the way Android produces it, after the app's DER to r||s conversion", async () => {
    const device = makeDevice();
    expect(device.publicKey).toHaveLength(86);
    const message = deviceProofMessage("refresh", TX1, "1700000000000");
    expect(message).toBe(`${DEVICE_PROOF_CONTEXT}:refresh:${TX1}:1700000000000`);

    const data = Buffer.from(message, "utf8");
    const converted = derToP1363(nodeSign("sha256", data, device.privateKey));
    // Node's own reader is the reference for the conversion. (Two signatures over the same text never
    // compare equal: ECDSA picks a fresh nonce each time, so the bytes are checked by verifying them.)
    expect(converted).toHaveLength(64);
    expect(nodeVerify(null, data, { key: device.nodePublic, dsaEncoding: "ieee-p1363" }, converted)).toBe(true);
    expect(nodeVerify(null, data, { key: device.nodePublic, dsaEncoding: "ieee-p1363" }, nodeSign("sha256", data, device.privateKey))).toBe(false);

    const signature = converted.toString("base64url");
    expect(await verifyDeviceProof(device.publicKey, message, signature)).toBe(true);
    expect(await verifyDeviceProof(device.publicKey, message, signature.slice(0, -4) + "AAAA")).toBe(false);
    expect(await verifyDeviceProof(device.publicKey, `${message}x`, signature)).toBe(false);
    expect(await verifyDeviceProof(makeDevice().publicKey, message, signature)).toBe(false);
    expect(await verifyDeviceProof(device.publicKey, message, nodeSign("sha256", data, device.privateKey).toString("base64url"))).toBe(false);
    expect(await verifyDeviceProof(device.publicKey, message, undefined)).toBe(false);
  });

  it("accepts only a P-256 point as a device key", () => {
    const device = makeDevice();
    expect(normalizeDeviceKey(device.publicKey)).toBe(device.publicKey);
    // 64 random bytes are almost never a point on the curve.
    expect(normalizeDeviceKey(randomBytes(64).toString("base64url"))).toBeNull();
    expect(normalizeDeviceKey(randomBytes(63).toString("base64url"))).toBeNull();
    expect(normalizeDeviceKey(`${device.publicKey.slice(0, 43)}A${device.publicKey.slice(44)}`)).toBeNull();
    expect(normalizeDeviceKey("")).toBeNull();
    expect(normalizeDeviceKey(null)).toBeNull();
    expect(normalizeDeviceKey(42)).toBeNull();
  });

  it("accepts a proof timestamp only inside the clock window", () => {
    const now = 1_700_000_000_000;
    expect(parseProofTimestamp(now, now)).toBe(now);
    expect(parseProofTimestamp(now + 299_999, now)).toBe(now + 299_999);
    expect(parseProofTimestamp(now - 5 * 60_000, now)).toBe(now - 5 * 60_000);
    expect(parseProofTimestamp(now + 5 * 60_000 + 1, now)).toBeNull();
    expect(parseProofTimestamp(String(now), now)).toBeNull();
    expect(parseProofTimestamp(now + 0.5, now)).toBeNull();
    expect(parseProofTimestamp(undefined, now)).toBeNull();
  });
});

describe("POST /api/donate/create with a device key", () => {
  it("keeps one live invoice per participant, tier and device", async () => {
    const t = await setup();
    const phone = makeDevice();
    const tablet = makeDevice();

    const first = await t.create(HASH, phone);
    expect(first.reused).toBe(false);
    const again = await t.create(HASH, phone);
    expect(again).toMatchObject({ transaction_id: first.transaction_id, reused: true });
    expect((await t.stored(first.transaction_id))!.device_key).toBe(phone.publicKey);

    // The same participant on another device gets an invoice of its own: it will be bound to that device.
    const other = await t.create(HASH, tablet);
    expect(other.reused).toBe(false);
    expect(other.transaction_id).not.toBe(first.transaction_id);
    expect((await t.stored(other.transaction_id))!.device_key).toBe(tablet.publicKey);

    // An app that names no device keeps the pointer it has always used.
    const legacy = await t.create(HASH, null);
    expect(legacy.reused).toBe(false);
    expect((await t.stored(legacy.transaction_id))!.device_key).toBeNull();
    expect(await t.kv.get(`pending:${HASH}:${TIER}`)).toBe(legacy.transaction_id);
    expect(await t.kv.get(`pending:${HASH}:${TIER}:${phone.publicKey}`)).toBe(first.transaction_id);
    expect(t.fetchMock).toHaveBeenCalledTimes(3);
  });

  it("refuses a device key that is not a P-256 point, before Mayar is called", async () => {
    const t = await setup();
    const res = await t.call("POST", "/api/donate/create", { user_hash: HASH, tier: TIER, device_key: randomBytes(64).toString("base64url") });
    expect(res.status).toBe(400);
    expect(res.json.error).toBe("invalid_device_key");
    expect(t.fetchMock).not.toHaveBeenCalled();
  });
});

describe("the license a paid transaction issues", () => {
  it("is bound to the device and carries an expiry when the invoice named one", async () => {
    const t = await setup();
    const phone = makeDevice();
    const token = await t.donate(phone);
    const payload = decode(token);
    const issuedAt = Date.parse(payload.issued_at);
    expect(payload.v).toBe(2);
    expect(payload).toMatchObject({ user_hash: HASH, tier: TIER, tx: TX1, device_key: phone.publicKey });
    expect(Date.parse((payload as LicensePayloadV2).expires_at) - issuedAt).toBe(30 * DAY_MS);
    const verified = await verifyLicenseToken(token, t.keys.rawPublic);
    expect(verified).not.toBeNull();
    expect(await verifyLicenseToken(token, t.keys.rawPublic)).toMatchObject({ v: 2, tx: TX1, device_key: phone.publicKey });
  });

  it("keeps the exact v1 shape for an app that named no device", async () => {
    const t = await setup();
    const token = await t.donate(null);
    const payload = decode(token);
    expect(Object.keys(payload)).toEqual(["user_hash", "tier", "unlocked_themes", "issued_at"]);
    const verified = await verifyLicenseToken(token, t.keys.rawPublic);
    expect(verified).toEqual({ user_hash: HASH, tier: TIER, unlocked_themes: expect.any(Array), issued_at: payload.issued_at });
    expect("v" in (verified as object)).toBe(false);
  });

  it("takes the offline life from LICENSE_TOKEN_TTL_SECONDS, within bounds", async () => {
    const cases: Array<[Record<string, string>, number]> = [
      [{}, 30 * DAY_MS],
      [{ LICENSE_TOKEN_TTL_SECONDS: "3600" }, 3_600_000],
      [{ LICENSE_TOKEN_TTL_SECONDS: "7776000" }, 90 * DAY_MS],
      [{ LICENSE_TOKEN_TTL_SECONDS: "abc" }, 30 * DAY_MS],
      [{ LICENSE_TOKEN_TTL_SECONDS: "30" }, 30 * DAY_MS],
      [{ LICENSE_TOKEN_TTL_SECONDS: "999999999" }, 30 * DAY_MS],
    ];
    for (const [env, expected] of cases) {
      const t = await setup(env);
      const payload = decode(await t.donate(makeDevice())) as LicensePayloadV2;
      expect(Date.parse(payload.expires_at) - Date.parse(payload.issued_at), JSON.stringify(env)).toBe(expected);
    }
  });
});

describe("POST /api/license/refresh", () => {
  it("renews for the bound device and writes nothing", async () => {
    const t = await setup();
    const phone = makeDevice();
    const token = await t.donate(phone);
    t.advance(20 * DAY_MS);
    const writes = t.kv.puts.length;

    const res = await t.refresh(token, phone);
    expect(res.status).toBe(200);
    expect(res.json.legacy).toBe(false);
    const fresh = decode(res.json.license_token) as LicensePayloadV2;
    expect(fresh.issued_at).toBe(new Date(T0 + 20 * DAY_MS).toISOString());
    expect(Date.parse(fresh.expires_at) - Date.parse(fresh.issued_at)).toBe(30 * DAY_MS);
    expect(fresh).toMatchObject({ v: 2, tx: TX1, device_key: phone.publicKey, user_hash: HASH, tier: TIER });
    expect(res.json.expires_at).toBe(fresh.expires_at);
    expect(t.kv.puts).toHaveLength(writes);
  });

  it("still renews a license that has already lapsed, as long as the record backs it", async () => {
    const t = await setup();
    const phone = makeDevice();
    const token = await t.donate(phone);
    t.advance(31 * DAY_MS);
    expect((await t.refresh(token, phone)).status).toBe(200);
  });

  it("answers legacy for a v1 license: nothing to renew", async () => {
    const t = await setup();
    const res = await t.call("POST", "/api/license/refresh", { license_token: await t.donate(null) });
    expect(res.status).toBe(200);
    expect(res.json).toEqual({ legacy: true, license_token: null, expires_at: null });
  });

  it("refuses another device, a stale timestamp and a token that was tampered with", async () => {
    const t = await setup();
    const phone = makeDevice();
    const token = await t.donate(phone);
    const tx = decode(token).tx as string;

    const thief = await t.call("POST", "/api/license/refresh", {
      license_token: token,
      ts: T0,
      sig: prove(makeDevice(), deviceProofMessage("refresh", tx, String(T0))),
    });
    expect(thief.status).toBe(403);
    expect(thief.json.error).toBe("invalid_device_proof");

    const staleAt = T0 + 5 * 60_000 + 1;
    const stale = await t.call("POST", "/api/license/refresh", {
      license_token: token,
      ts: staleAt,
      sig: prove(phone, deviceProofMessage("refresh", tx, String(staleAt))),
    });
    expect(stale.status).toBe(400);
    expect(stale.json.error).toBe("stale_proof");

    const missing = await t.call("POST", "/api/license/refresh", { license_token: token });
    expect(missing.status).toBe(400);

    const tampered = await t.call("POST", "/api/license/refresh", { license_token: `${token.slice(0, -4)}AAAA` });
    expect(tampered.status).toBe(400);
    expect(tampered.json.error).toBe("invalid_license");

    // A proof made for the restore endpoint is not a refresh.
    const cross = await t.call("POST", "/api/license/refresh", {
      license_token: token,
      ts: T0,
      sig: prove(phone, deviceProofMessage("restore", tx, String(T0))),
    });
    expect(cross.status).toBe(403);
  });

  it("stops once the record is revoked", async () => {
    const t = await setup();
    const phone = makeDevice();
    const token = await t.donate(phone);
    const record = (await t.stored(TX1))!;
    await t.kv.put(`tx:${TX1}`, JSON.stringify({ ...record, revoked_at: "2026-12-13T00:00:00.000Z" }));
    const res = await t.refresh(token, phone);
    expect(res.status).toBe(410);
    expect(res.json.error).toBe("license_revoked");
  });

  it("is rate limited through the bindings", async () => {
    const limiter = new FakeLimiter(2);
    const t = await setup({}, { ip: limiter, global: limiter });
    const phone = makeDevice();
    const token = await t.donate(phone);
    expect((await t.refresh(token, phone)).status).toBe(200);
    expect((await t.refresh(token, phone)).status).toBe(200);
    const blocked = await t.refresh(token, phone);
    expect(blocked.status).toBe(429);
  });

  it("rejects methods other than POST", async () => {
    const t = await setup();
    expect((await t.call("GET", "/api/license/refresh")).status).toBe(405);
  });
});

describe("POST /api/license/restore", () => {
  it("moves the license to a new device, for one write, and cuts the old device off", async () => {
    const t = await setup();
    const old = makeDevice();
    const fresh = makeDevice();
    const token = await t.donate(old);
    const writes = t.kv.puts.length;

    const res = await t.restore(TX1, HASH, fresh);
    expect(res.status).toBe(200);
    expect(decode(res.json.license_token)).toMatchObject({ v: 2, tx: TX1, device_key: fresh.publicKey, user_hash: HASH });
    expect(t.kv.puts).toHaveLength(writes + 1);
    expect(t.kv.puts.at(-1)).toBe(`tx:${TX1}`);
    expect((await t.stored(TX1))).toMatchObject({ device_key: fresh.publicKey, rebind_count: 1 });

    expect((await t.refresh(token, old)).json).toMatchObject({ error: "license_moved" });
    expect((await t.refresh(res.json.license_token, fresh)).status).toBe(200);
  });

  it("accepts a Mayar transaction id as the reference", async () => {
    const t = await setup();
    const order = await t.create(HASH, makeDevice());
    await t.pay(order);
    const res = await t.restore(order.mayar_transaction_id, HASH, makeDevice());
    expect(res.status).toBe(200);
  });

  it("needs the payment reference, the owner's hash and the new device's proof", async () => {
    const t = await setup();
    await t.donate(makeDevice());
    const fresh = makeDevice();

    const unknown = await t.restore("00000000-0000-4000-8000-000000000000", HASH, fresh);
    expect(unknown.status).toBe(404);
    expect(unknown.json.error).toBe("license_not_found");

    const stranger = await t.restore(TX1, "b".repeat(64), fresh);
    expect(stranger.status).toBe(403);
    expect(stranger.json.error).toBe("license_not_owned");

    const badProof = await t.call("POST", "/api/license/restore", {
      reference: TX1,
      user_hash: HASH,
      device_key: fresh.publicKey,
      ts: T0,
      sig: prove(makeDevice(), deviceProofMessage("restore", TX1, String(T0))),
    });
    expect(badProof.status).toBe(403);
    expect(badProof.json.error).toBe("invalid_device_proof");

    // A reference with a colon cannot be signed safely.
    const colon = await t.restore("tx:1", HASH, fresh);
    expect(colon.status).toBe(400);
    expect(colon.json.error).toBe("invalid_reference");
  });

  it("answers a device that is already bound without a write or a spent move", async () => {
    const t = await setup();
    const phone = makeDevice();
    const order = await t.create(HASH, phone);
    await t.pay(order);
    const writes = t.kv.puts.length;
    expect((await t.restore(TX1, HASH, phone)).status).toBe(200);
    expect(t.kv.puts).toHaveLength(writes);
    expect((await t.stored(TX1))!.rebind_count).toBeUndefined();
  });

  it("caps the number of moves", async () => {
    const t = await setup({ LICENSE_MAX_REBINDS: "1" });
    await t.donate(makeDevice());
    expect((await t.restore(TX1, HASH, makeDevice())).status).toBe(200);
    const second = await t.restore(TX1, HASH, makeDevice());
    expect(second.status).toBe(409);
    expect(second.json.error).toBe("rebind_limit_reached");
  });

  it("turns a v1 license into a device-bound one", async () => {
    const t = await setup();
    const v1 = await t.donate(null);
    expect(decode(v1).v).toBeUndefined();
    const phone = makeDevice();
    const res = await t.restore(TX1, HASH, phone);
    expect(res.status).toBe(200);
    expect(decode(res.json.license_token)).toMatchObject({ v: 2, device_key: phone.publicKey });
    expect((await t.call("POST", "/api/license/refresh", { license_token: v1 })).json.legacy).toBe(true);
  });

  it("refuses an unpaid and a revoked transaction", async () => {
    const t = await setup();
    const pending = await t.create(HASH, makeDevice());
    const unpaid = await t.restore(pending.transaction_id, HASH, makeDevice());
    expect(unpaid.status).toBe(409);
    expect(unpaid.json.error).toBe("not_paid");

    await t.pay(pending);
    const record = (await t.stored(pending.transaction_id))!;
    await t.kv.put(`tx:${pending.transaction_id}`, JSON.stringify({ ...record, revoked_at: "2026-12-13T00:00:00.000Z" }));
    const revoked = await t.restore(pending.transaction_id, HASH, makeDevice());
    expect(revoked.status).toBe(410);
    expect(revoked.json.error).toBe("license_revoked");
  });
});

describe("supporter status on /api/buddy with a v2 license", () => {
  it("needs a proof from the bound device, and a record that still backs the license", async () => {
    const t = await setup();
    const phone = makeDevice();
    const token = await t.donate(phone);
    const proof = { device_ts: T0, device_sig: prove(phone, deviceProofMessage("buddy", TX1, String(T0))) };

    const bare = await t.call("POST", "/api/buddy/register", { nickname: "Bare", license_token: token });
    expect(bare.status).toBe(201);
    expect(bare.json.supporter).toBe(false);
    expect(bare.json.friend_limit).toBe(5);

    const copyOnAnotherPhone = await t.call("POST", "/api/buddy/register", {
      nickname: "Copy",
      license_token: token,
      device_ts: T0,
      device_sig: prove(makeDevice(), deviceProofMessage("buddy", TX1, String(T0))),
    });
    expect(copyOnAnotherPhone.json.supporter).toBe(false);

    const pro = await t.call("POST", "/api/buddy/register", { nickname: "Pro", license_token: token, ...proof });
    expect(pro.json).toMatchObject({ supporter: true, friend_limit: 200 });

    // The profile route explains what was missing instead of staying silent.
    const account = { handle: bare.json.handle, secret: bare.json.secret };
    const auth = { Authorization: `Buddy ${account.handle}.${account.secret}` };
    const withoutProof = await handleRequest(
      new Request("https://donate.test/api/buddy/profile", { method: "POST", headers: { "Content-Type": "application/json", ...auth }, body: JSON.stringify({ license_token: token }) }),
      { ED25519_PUBLIC_KEY: t.keys.rawPublic },
      { kv: t.kv, buddyDb: t.buddyDb },
    );
    expect(withoutProof.status).toBe(400);
    expect(((await withoutProof.json()) as Record<string, unknown>).error).toBe("device_proof_required");

    const withProof = await handleRequest(
      new Request("https://donate.test/api/buddy/profile", { method: "POST", headers: { "Content-Type": "application/json", ...auth }, body: JSON.stringify({ license_token: token, ...proof }) }),
      { ED25519_PUBLIC_KEY: t.keys.rawPublic },
      { kv: t.kv, buddyDb: t.buddyDb, now: () => T0 },
    );
    expect(withProof.status).toBe(200);
    expect(((await withProof.json()) as Record<string, unknown>).supporter).toBe(true);

    // A refund withdraws the supporter status with the license.
    const record = (await t.stored(TX1))!;
    await t.kv.put(`tx:${TX1}`, JSON.stringify({ ...record, revoked_at: "2026-12-13T00:00:00.000Z" }));
    const revoked = await handleRequest(
      new Request("https://donate.test/api/buddy/profile", { method: "POST", headers: { "Content-Type": "application/json", ...auth }, body: JSON.stringify({ license_token: token, ...proof }) }),
      { ED25519_PUBLIC_KEY: t.keys.rawPublic },
      { kv: t.kv, buddyDb: t.buddyDb, now: () => T0 },
    );
    expect(revoked.status).toBe(410);
    expect(((await revoked.json()) as Record<string, unknown>).error).toBe("license_revoked");
  });
});
