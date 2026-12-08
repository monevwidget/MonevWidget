import { describe, expect, it, vi } from "vitest";
import {
  CloudflareKVAdapter,
  InMemoryKVStore,
  getTransaction,
  indexMayarReferences,
  resolveTransactionByRefs,
  saveTransaction,
} from "../src/storage/kv.js";
import type { TransactionRecord } from "../src/types.js";

function makeRecord(overrides: Partial<TransactionRecord> = {}): TransactionRecord {
  return {
    transaction_id: "tx-12345678",
    user_hash: "b".repeat(64),
    tier: "esteh_5k",
    amount: 5000,
    currency: "IDR",
    status: "PENDING",
    mayar_id: "mayar-inv-001",
    mayar_transaction_id: "mayar-tx-001",
    qris_payload: null,
    qris_image_url: null,
    payment_url: "https://sandbox.mayar.club/invoices/test",
    created_at: "2026-12-08T13:00:00.000Z",
    expires_at: "2026-12-08T14:00:00.000Z",
    paid_at: null,
    unlocked_themes: null,
    license_token: null,
    ...overrides,
  };
}

describe("KV storage adapters", () => {
  it("InMemoryKVStore supports put, get, delete, and deterministic TTL expiration", async () => {
    let nowMs = 1_700_000_000_000;
    const kv = new InMemoryKVStore(() => nowMs);

    await kv.put("k1", "v1", { expirationTtl: 60 });
    await kv.put("k2", "v2");

    expect(await kv.get("k1")).toBe("v1");
    expect(await kv.get("k2")).toBe("v2");
    expect(kv.keys()).toEqual(["k1", "k2"]);

    nowMs += 59_000;
    expect(await kv.get("k1")).toBe("v1");

    nowMs += 1_000;
    expect(await kv.get("k1")).toBeNull();
    expect(await kv.get("k2")).toBe("v2");

    await kv.delete("k2");
    expect(await kv.get("k2")).toBeNull();
  });

  it("CloudflareKVAdapter delegates get/put/delete to KVNamespace", async () => {
    const get = vi.fn().mockResolvedValue('{"hello":"world"}');
    const put = vi.fn().mockResolvedValue(undefined);
    const del = vi.fn().mockResolvedValue(undefined);

    const mockNamespace = {
      get,
      put,
      delete: del,
    } as unknown as KVNamespace;

    const adapter = new CloudflareKVAdapter(mockNamespace);
    expect(await adapter.get("tx:1")).toBe('{"hello":"world"}');
    expect(get).toHaveBeenCalledWith("tx:1", "text");

    await adapter.put("tx:1", "val", { expirationTtl: 120 });
    expect(put).toHaveBeenCalledWith("tx:1", "val", { expirationTtl: 120 });

    await adapter.put("tx:2", "val2");
    expect(put).toHaveBeenCalledWith("tx:2", "val2");

    await adapter.delete("tx:1");
    expect(del).toHaveBeenCalledWith("tx:1");
  });

  it("resolves transactions via direct ID or indexed Mayar references", async () => {
    const kv = new InMemoryKVStore();
    const record = makeRecord();

    await saveTransaction(kv, record, 3600);
    await indexMayarReferences(kv, record.transaction_id, [record.mayar_id, record.mayar_transaction_id], 3600);

    expect(await getTransaction(kv, record.transaction_id)).toEqual(record);
    expect(await resolveTransactionByRefs(kv, record.transaction_id, [])).toEqual(record);
    expect(await resolveTransactionByRefs(kv, null, ["mayar-tx-001"])).toEqual(record);
    expect(await resolveTransactionByRefs(kv, null, ["unknown", "mayar-inv-001"])).toEqual(record);
    expect(await resolveTransactionByRefs(kv, "missing", ["unknown"])).toBeNull();
  });
});
