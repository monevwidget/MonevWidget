import type { KVPutOptions, KVStore, TransactionRecord } from "../types.js";

const TX_PREFIX = "tx:";
const MAYAR_REF_PREFIX = "mayar_ref:";

export class CloudflareKVAdapter implements KVStore {
  constructor(private readonly namespace: KVNamespace) {}

  async get(key: string): Promise<string | null> {
    return this.namespace.get(key, "text");
  }

  async put(key: string, value: string, options?: KVPutOptions): Promise<void> {
    if (options?.expirationTtl !== undefined) {
      await this.namespace.put(key, value, { expirationTtl: options.expirationTtl });
      return;
    }
    await this.namespace.put(key, value);
  }

  async delete(key: string): Promise<void> {
    await this.namespace.delete(key);
  }
}

interface InMemoryEntry {
  value: string;
  expiresAtMs: number | null;
}

export class InMemoryKVStore implements KVStore {
  private readonly store = new Map<string, InMemoryEntry>();

  constructor(private readonly now: () => number = () => Date.now()) {}

  async get(key: string): Promise<string | null> {
    const entry = this.store.get(key);
    if (!entry) {
      return null;
    }
    if (entry.expiresAtMs !== null && this.now() >= entry.expiresAtMs) {
      this.store.delete(key);
      return null;
    }
    return entry.value;
  }

  async put(key: string, value: string, options?: KVPutOptions): Promise<void> {
    const expiresAtMs =
      options?.expirationTtl !== undefined ? this.now() + options.expirationTtl * 1000 : null;
    this.store.set(key, { value, expiresAtMs });
  }

  async delete(key: string): Promise<void> {
    this.store.delete(key);
  }

  keys(): string[] {
    const activeKeys: string[] = [];
    for (const [key, entry] of this.store.entries()) {
      if (entry.expiresAtMs !== null && this.now() >= entry.expiresAtMs) {
        this.store.delete(key);
        continue;
      }
      activeKeys.push(key);
    }
    return activeKeys;
  }
}

export function resolveKVStore(kvBinding: KVNamespace | undefined, override?: KVStore): KVStore {
  if (override) {
    return override;
  }
  if (kvBinding) {
    return new CloudflareKVAdapter(kvBinding);
  }
  throw new Error("DONATIONS_KV binding is not configured");
}

export function txStorageKey(transactionId: string): string {
  return `${TX_PREFIX}${transactionId}`;
}

export function mayarRefStorageKey(mayarRef: string): string {
  return `${MAYAR_REF_PREFIX}${mayarRef}`;
}

const PENDING_PREFIX = "pending:";

/**
 * One live invoice per participant, tier and device. The device matters: an invoice names the device
 * its license will be bound to, so a second phone of the same participant must get its own invoice
 * instead of inheriting one it could never unlock. Clients without a device key (apps before 0.1.3)
 * keep the old key, so their invoices stay reusable across the upgrade.
 */
export function pendingStorageKey(userHash: string, tier: string, deviceKey?: string | null): string {
  const device = deviceKey ? `:${deviceKey}` : "";
  return `${PENDING_PREFIX}${userHash}:${tier}${device}`;
}

/** The pointer lapses with the payment TTL, so it can never point at a transaction for longer than that payment lives. */
export async function setPendingIndex(
  kv: KVStore,
  userHash: string,
  tier: string,
  transactionId: string,
  ttlSeconds: number,
  deviceKey?: string | null,
): Promise<void> {
  await kv.put(pendingStorageKey(userHash, tier, deviceKey), transactionId, { expirationTtl: ttlSeconds });
}

/**
 * The transaction a new create may hand back, or null when a fresh invoice is needed.
 * A pointer at a transaction that was paid, expired, purged or made for another device is simply
 * ignored: the caller overwrites it.
 */
export async function findReusablePending(
  kv: KVStore,
  userHash: string,
  tier: string,
  nowMs: number,
  deviceKey?: string | null,
): Promise<TransactionRecord | null> {
  const transactionId = await kv.get(pendingStorageKey(userHash, tier, deviceKey));
  if (!transactionId) {
    return null;
  }
  const record = await getTransaction(kv, transactionId);
  if (
    !record ||
    record.status !== "PENDING" ||
    record.user_hash !== userHash ||
    record.tier !== tier ||
    (record.device_key ?? null) !== (deviceKey ?? null)
  ) {
    return null;
  }
  const expiresAtMs = Date.parse(record.expires_at);
  if (Number.isNaN(expiresAtMs) || nowMs >= expiresAtMs) {
    return null;
  }
  return record;
}

const QUOTA_PREFIX = "quota:create:";

function utcDayTag(nowMs: number): string {
  return new Date(nowMs).toISOString().slice(0, 10);
}

/** One counter per UTC day, because the KV free tier resets its write budget at 00:00 UTC. */
export function dailyQuotaKey(nowMs: number): string {
  return `${QUOTA_PREFIX}${utcDayTag(nowMs)}`;
}

/** Seconds until the UTC day ends, plus an hour so the counter outlives the day it counts. */
export function dailyQuotaTtlSeconds(nowMs: number): number {
  const nextDayMs = Date.parse(`${utcDayTag(nowMs)}T00:00:00.000Z`) + 86_400_000;
  return Math.max(60, Math.ceil((nextDayMs - nowMs) / 1000) + 3600);
}

export async function saveTransaction(
  kv: KVStore,
  record: TransactionRecord,
  ttlSeconds?: number,
): Promise<void> {
  const options = ttlSeconds !== undefined ? { expirationTtl: ttlSeconds } : undefined;
  await kv.put(txStorageKey(record.transaction_id), JSON.stringify(record), options);
}

export async function getTransaction(
  kv: KVStore,
  transactionId: string,
): Promise<TransactionRecord | null> {
  const raw = await kv.get(txStorageKey(transactionId));
  if (!raw) {
    return null;
  }
  try {
    return JSON.parse(raw) as TransactionRecord;
  } catch {
    return null;
  }
}

export async function indexMayarReferences(
  kv: KVStore,
  transactionId: string,
  references: Array<string | null | undefined>,
  ttlSeconds?: number,
): Promise<void> {
  const seen = new Set<string>();
  const options = ttlSeconds !== undefined ? { expirationTtl: ttlSeconds } : undefined;
  for (const ref of references) {
    if (!ref) {
      continue;
    }
    const trimmed = ref.trim();
    if (!trimmed || seen.has(trimmed)) {
      continue;
    }
    seen.add(trimmed);
    await kv.put(mayarRefStorageKey(trimmed), transactionId, options);
  }
}

export async function resolveTransactionByRefs(
  kv: KVStore,
  directTransactionId: string | null | undefined,
  mayarRefs: Array<string | null | undefined>,
): Promise<TransactionRecord | null> {
  if (directTransactionId) {
    const direct = await getTransaction(kv, directTransactionId.trim());
    if (direct) {
      return direct;
    }
  }
  for (const ref of mayarRefs) {
    if (!ref) {
      continue;
    }
    const txId = await kv.get(mayarRefStorageKey(ref.trim()));
    if (txId) {
      const record = await getTransaction(kv, txId);
      if (record) {
        return record;
      }
    }
  }
  return null;
}
