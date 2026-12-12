import { getTransaction, indexMayarReferences, saveTransaction } from "../storage/kv.js";
import { getTierDefinition } from "../tiers.js";
import { mintLicenseToken } from "./licensePolicy.js";
import type { Env, KVStore, TransactionRecord } from "../types.js";

export type FulfillmentResult =
  | { ok: true; idempotent: boolean; record: TransactionRecord }
  | { ok: false; status: number; error: string; message: string };

/**
 * Single settlement function shared by the webhook and the status-poll fallback.
 *
 * Callers MUST have already verified payment (official Mayar `paid` status and
 * `amount >= record.amount`). This function is idempotent against domain state:
 * a transaction that is already `PAID` with a license keeps its original token.
 */
export async function fulfillPaidTransaction(
  kv: KVStore,
  existing: TransactionRecord,
  env: Env,
  nowMs: number,
): Promise<FulfillmentResult> {
  if (existing.status === "PAID" && existing.license_token) {
    return { ok: true, idempotent: true, record: existing };
  }

  // Re-read the latest stored state to narrow the race window between the
  // webhook and a concurrent status poll (KV has no compare-and-swap).
  const latest = (await getTransaction(kv, existing.transaction_id)) ?? existing;
  if (latest.status === "PAID" && latest.license_token) {
    return { ok: true, idempotent: true, record: latest };
  }

  const privateKeySecret = env.ED25519_PRIVATE_KEY?.trim();
  if (!privateKeySecret) {
    return {
      ok: false,
      status: 500,
      error: "server_misconfigured",
      message: "ED25519_PRIVATE_KEY secret is not configured",
    };
  }

  if (!getTierDefinition(latest.tier)) {
    return {
      ok: false,
      status: 500,
      error: "invalid_transaction_tier",
      message: "Stored transaction has unknown tier",
    };
  }

  const issuedAtIso = new Date(nowMs).toISOString();
  let licenseToken: string;
  let unlockedThemes: string[];
  try {
    licenseToken = (await mintLicenseToken(latest, env, nowMs)).token;
    unlockedThemes = [...getTierDefinition(latest.tier)!.unlockedThemes];
  } catch (err) {
    return {
      ok: false,
      status: 500,
      error: "signing_error",
      message: err instanceof Error ? err.message : "Failed to sign license payload",
    };
  }

  const updated: TransactionRecord = {
    ...latest,
    status: "PAID",
    paid_at: issuedAtIso,
    unlocked_themes: unlockedThemes,
    license_token: licenseToken,
  };

  // Persist paid transactions and Mayar reference indices without TTL so status
  // polling and idempotent webhook retries remain durable beyond 24h.
  await saveTransaction(kv, updated);
  await indexMayarReferences(kv, updated.transaction_id, [
    updated.mayar_id,
    updated.mayar_transaction_id,
  ]);

  return { ok: true, idempotent: false, record: updated };
}
