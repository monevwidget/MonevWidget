import { describe, expect, it } from "vitest";
import { verifyLicenseToken } from "../src/crypto/ed25519.js";
import { fulfillPaidTransaction } from "../src/services/fulfillment.js";
import { InMemoryKVStore, saveTransaction } from "../src/storage/kv.js";
import { DONATION_TIERS, getTierDefinition } from "../src/tiers.js";
import { handleRequest } from "../src/router.js";
import type { Env, TransactionRecord } from "../src/types.js";

const ALL_PAID = ["pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob"];

async function newKeys() {
  const kp = (await crypto.subtle.generateKey({ name: "Ed25519" }, true, ["sign", "verify"])) as CryptoKeyPair;
  const toB64 = (buf: ArrayBuffer) => btoa(String.fromCharCode(...new Uint8Array(buf)));
  return {
    pkcs8: toB64((await crypto.subtle.exportKey("pkcs8", kp.privateKey)) as ArrayBuffer),
    raw: toB64((await crypto.subtle.exportKey("raw", kp.publicKey)) as ArrayBuffer),
  };
}

function pendingRecord(tier: TransactionRecord["tier"], amount: number): TransactionRecord {
  return {
    transaction_id: `tx-${tier}-0001`,
    user_hash: "d".repeat(64),
    tier,
    amount,
    currency: "IDR",
    status: "PENDING",
    mayar_id: null,
    mayar_transaction_id: null,
    qris_payload: null,
    qris_image_url: null,
    payment_url: null,
    created_at: "2026-12-09T00:00:00.000Z",
    expires_at: "2026-12-09T01:00:00.000Z",
    paid_at: null,
    unlocked_themes: null,
    license_token: null,
  };
}

describe("single supporter bundle", () => {
  it("makes kopi_10k unlock every paid theme and keeps legacy tiers readable", () => {
    expect([...DONATION_TIERS.kopi_10k.unlockedThemes]).toEqual(ALL_PAID);
    expect(DONATION_TIERS.kopi_10k.legacy).toBeUndefined();

    expect([...DONATION_TIERS.esteh_5k.unlockedThemes]).toEqual(["pixel_cat"]);
    expect(DONATION_TIERS.esteh_5k.legacy).toBe(true);
    expect(DONATION_TIERS.paket_25k.legacy).toBe(true);
    expect(DONATION_TIERS.esteh_5k.amountIdr).toBe(5000);
    expect(DONATION_TIERS.paket_25k.amountIdr).toBe(25000);

    for (const id of ["esteh_5k", "kopi_10k", "paket_25k"]) {
      expect(getTierDefinition(id)?.id).toBe(id);
    }
  });

  it("signs a license with all 4 themes when a kopi_10k transaction is fulfilled", async () => {
    const keys = await newKeys();
    const kv = new InMemoryKVStore();
    const record = pendingRecord("kopi_10k", 10000);
    await saveTransaction(kv, record);
    const env: Env = { ED25519_PRIVATE_KEY: keys.pkcs8 };

    const result = await fulfillPaidTransaction(kv, record, env, Date.parse("2026-12-09T00:10:00.000Z"));
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.record.unlocked_themes).toEqual(ALL_PAID);

    const license = await verifyLicenseToken(String(result.record.license_token), keys.raw);
    expect(license).toEqual({
      user_hash: "d".repeat(64),
      tier: "kopi_10k",
      unlocked_themes: ALL_PAID,
      issued_at: "2026-12-09T00:10:00.000Z",
    });
  });

  it("still fulfills a pending legacy esteh_5k transaction with its original theme list", async () => {
    const keys = await newKeys();
    const kv = new InMemoryKVStore();
    const record = pendingRecord("esteh_5k", 5000);
    await saveTransaction(kv, record);

    const result = await fulfillPaidTransaction(
      kv,
      record,
      { ED25519_PRIVATE_KEY: keys.pkcs8 },
      Date.parse("2026-12-09T00:10:00.000Z"),
    );
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.record.unlocked_themes).toEqual(["pixel_cat"]);
  });

  it("reports the bundle and the legacy flags on /health", async () => {
    const res = await handleRequest(new Request("https://donate.test/health"), {}, { kv: new InMemoryKVStore() });
    const body = (await res.json()) as { tiers: Array<{ id: string; legacy: boolean; unlocked_themes: string[] }> };
    const byId: Record<string, { id: string; legacy: boolean; unlocked_themes: string[] } | undefined> =
      Object.fromEntries(body.tiers.map((t) => [t.id, t]));
    expect(byId.kopi_10k).toMatchObject({ legacy: false, unlocked_themes: ALL_PAID });
    expect(byId.esteh_5k?.legacy).toBe(true);
    expect(byId.paket_25k?.legacy).toBe(true);
  });
});
