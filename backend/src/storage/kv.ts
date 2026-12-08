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
