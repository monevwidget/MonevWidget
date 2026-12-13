import { describe, expect, it, vi } from "vitest";
import { bytesToBase64 } from "../src/crypto/ed25519.js";
import { handleRequest } from "../src/router.js";
import { InMemoryKVStore } from "../src/storage/kv.js";
import { createTestBuddyDb } from "./helpers/sqliteD1.js";
import type { Env, KVPutOptions, RuntimeDeps, TransactionRecord } from "../src/types.js";

/** KV that starts failing every write once `failWrites` flips, like an exhausted free-tier quota. */
class QuotaKV extends InMemoryKVStore {
  failWrites = false;
  override async put(key: string, value: string, options?: KVPutOptions): Promise<void> {
    if (this.failWrites) {
      throw new Error("KV put() limit exceeded for the day.");
    }
    return super.put(key, value, options);
  }
}

async function privateKey(): Promise<string> {
  const kp = (await crypto.subtle.generateKey({ name: "Ed25519" }, true, ["sign", "verify"])) as CryptoKeyPair;
  return bytesToBase64(new Uint8Array((await crypto.subtle.exportKey("pkcs8", kp.privateKey)) as ArrayBuffer));
}

function pendingRecord(): TransactionRecord {
  return {
    transaction_id: "tx-quota-0001",
    user_hash: "e".repeat(64),
    tier: "kopi_10k",
    amount: 10000,
    currency: "IDR",
    status: "PENDING",
    mayar_id: "mayar-id-1",
    mayar_transaction_id: "mayar-tx-1",
    qris_payload: null,
    qris_image_url: null,
    payment_url: null,
    created_at: "2026-12-09T00:00:00.000Z",
    expires_at: "2026-12-09T23:00:00.000Z",
    paid_at: null,
    unlocked_themes: null,
    license_token: null,
  };
}

describe("donation path when KV writes start failing (quota exhausted)", () => {
  async function arrange() {
    const kv = new QuotaKV(() => Date.parse("2026-12-09T08:00:00.000Z"));
    const buddyDb = createTestBuddyDb();
    await kv.put("tx:tx-quota-0001", JSON.stringify(pendingRecord()));
    await kv.put("mayar_ref:mayar-tx-1", "tx-quota-0001");
    const env: Env = {
      MAYAR_API_BASE: "https://api.mayar.io/hl/v2",
      MAYAR_API_KEY: "k",
      MAYAR_WEBHOOK_TOKEN: "wh",
      ED25519_PRIVATE_KEY: await privateKey(),
    };
    const fetchImpl = vi.fn<typeof fetch>().mockImplementation(
      async () =>
        new Response(JSON.stringify({ statusCode: 200, data: { id: "mayar-tx-1", status: "paid", amount: 10000 } }), {
          status: 200,
        }),
    );
    const deps: RuntimeDeps = { kv, buddyDb, fetchImpl, now: () => Date.parse("2026-12-09T08:00:00.000Z") };
    return { kv, buddyDb, env, deps };
  }

  it("answers the Mayar webhook with a retryable 5xx and keeps the transaction PENDING", async () => {
    const { kv, buddyDb, env, deps } = await arrange();
    kv.failWrites = true;
    buddyDb.failWrites = true;

    const res = await handleRequest(
      new Request("https://donate.test/api/webhook/mayar?token=wh", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          event: "payment.received",
          data: { transactionId: "mayar-tx-1", status: "paid", amount: 10000 },
        }),
      }),
      env,
      deps,
    );
    expect(res.status).toBeGreaterThanOrEqual(500);
    expect(((await res.json()) as Record<string, unknown>).error).toBe("temporarily_unavailable");

    const stored = JSON.parse((await kv.get("tx:tx-quota-0001"))!) as TransactionRecord;
    expect(stored.status).toBe("PENDING");
    expect(stored.license_token).toBeNull();

    // When the quota is back, the redelivered webhook completes the payment.
    kv.failWrites = false;
    const retry = await handleRequest(
      new Request("https://donate.test/api/webhook/mayar?token=wh", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          event: "payment.received",
          data: { transactionId: "mayar-tx-1", status: "paid", amount: 10000 },
        }),
      }),
      env,
      deps,
    );
    expect(retry.status).toBe(200);
    expect(((await retry.json()) as Record<string, unknown>).status).toBe("PAID");
  });

  it("lets the status poll fail as a 5xx instead of losing the record or inventing a license", async () => {
    const { kv, buddyDb, env, deps } = await arrange();
    kv.failWrites = true;
    buddyDb.failWrites = true;

    const res = await handleRequest(new Request("https://donate.test/api/donate/status?tx=tx-quota-0001"), env, deps);
    expect(res.status).toBeGreaterThanOrEqual(500);

    const stored = JSON.parse((await kv.get("tx:tx-quota-0001"))!) as TransactionRecord;
    expect(stored.status).toBe("PENDING");

    kv.failWrites = false;
    const later = await handleRequest(
      new Request("https://donate.test/api/donate/status?tx=tx-quota-0001"),
      env,
      { ...deps, now: () => Date.parse("2026-12-09T08:01:00.000Z") },
    );
    expect(later.status).toBe(200);
    expect(((await later.json()) as Record<string, unknown>).status).toBe("PAID");
  });

  it("does not let a failing buddy registration touch donation reads", async () => {
    const { kv, buddyDb, env, deps } = await arrange();
    kv.failWrites = true;
    buddyDb.failWrites = true;

    const res = await handleRequest(
      new Request("https://donate.test/api/buddy/register", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ nickname: "Spam" }),
      }),
      env,
      deps,
    );
    expect(res.status).toBe(503);
    expect(await kv.get("tx:tx-quota-0001")).not.toBeNull();
  });
});
