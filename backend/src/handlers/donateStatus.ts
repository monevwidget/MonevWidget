import { jsonError, jsonResponse } from "../http.js";
import { checkMayarPaymentStatus } from "../mayar/client.js";
import { fulfillPaidTransaction } from "../services/fulfillment.js";
import { getTransaction, resolveKVStore, saveTransaction } from "../storage/kv.js";
import type { Env, KVStore, RuntimeDeps, TransactionRecord, TransactionStatus } from "../types.js";

const SAFE_TX_ID_REGEX = /^[a-zA-Z0-9_-]{8,128}$/;

/** Minimum interval between provider reads for one transaction (protects the 50 req/min Mayar key budget). */
export const POLL_CHECK_COOLDOWN_MS = 5_000;
/** Cloudflare KV minimum `expirationTtl` is 60 seconds. */
export const POLL_CHECK_KV_TTL_SECONDS = 60;
const EXPIRED_KV_RETENTION_SECONDS = 86_400;

export function pollCheckStorageKey(transactionId: string): string {
  return `poll_check:${transactionId}`;
}

/**
 * Claims the right to read the provider for this transaction. Returns false while
 * a previous read happened less than POLL_CHECK_COOLDOWN_MS ago.
 */
async function claimPollCheck(kv: KVStore, transactionId: string, nowMs: number): Promise<boolean> {
  const key = pollCheckStorageKey(transactionId);
  const raw = await kv.get(key);
  if (raw) {
    try {
      const parsed = JSON.parse(raw) as { checked_at_ms?: unknown };
      const checkedAtMs = typeof parsed.checked_at_ms === "number" ? parsed.checked_at_ms : NaN;
      if (Number.isFinite(checkedAtMs) && nowMs - checkedAtMs < POLL_CHECK_COOLDOWN_MS && nowMs >= checkedAtMs) {
        return false;
      }
    } catch {
      // Corrupt cooldown entry: overwrite it below.
    }
  }
  await kv.put(key, JSON.stringify({ checked_at_ms: nowMs }), {
    expirationTtl: POLL_CHECK_KV_TTL_SECONDS,
  });
  return true;
}

export async function handleDonateStatus(
  request: Request,
  env: Env,
  deps: RuntimeDeps = {},
): Promise<Response> {
  const url = new URL(request.url);
  const txId = url.searchParams.get("tx")?.trim() ?? "";

  if (!txId || !SAFE_TX_ID_REGEX.test(txId)) {
    return jsonError(400, "invalid_tx", "Missing or invalid query parameter 'tx'");
  }

  let kv;
  try {
    kv = resolveKVStore(env.DONATIONS_KV, deps.kv);
  } catch (err) {
    return jsonError(
      500,
      "server_misconfigured",
      err instanceof Error ? err.message : "KV storage unavailable",
    );
  }

  let record: TransactionRecord | null = await getTransaction(kv, txId);
  if (!record) {
    return jsonError(404, "transaction_not_found", "Transaction not found");
  }

  const nowMs = deps.now ? deps.now() : Date.now();
  const expiresAtMs = Date.parse(record.expires_at);
  let effectiveStatus: TransactionStatus = record.status;
  if (
    effectiveStatus === "PENDING" &&
    !Number.isNaN(expiresAtMs) &&
    nowMs > expiresAtMs
  ) {
    effectiveStatus = "EXPIRED";
  }

  // Active status polling fallback: confirm with Mayar when the webhook has not arrived yet.
  if (
    effectiveStatus === "PENDING" &&
    env.MAYAR_API_KEY?.trim() &&
    (record.mayar_transaction_id || record.mayar_id) &&
    (await claimPollCheck(kv, record.transaction_id, nowMs))
  ) {
    const check = await checkMayarPaymentStatus(record, env, deps.fetchImpl);
    if (check.state === "paid") {
      const result = await fulfillPaidTransaction(kv, record, env, nowMs);
      if (result.ok) {
        record = result.record;
        effectiveStatus = "PAID";
      }
      // On fulfillment failure stay PENDING; the next poll or webhook retries.
    } else if (check.state === "expired") {
      effectiveStatus = "EXPIRED";
      const expiredRecord: TransactionRecord = { ...record, status: "EXPIRED" };
      await saveTransaction(kv, expiredRecord, EXPIRED_KV_RETENTION_SECONDS);
      record = expiredRecord;
    }
    // "pending" and "unavailable" (network / 5xx / underpaid / mismatch) stay PENDING.
  }

  return jsonResponse({
    transaction_id: record.transaction_id,
    user_hash: record.user_hash,
    tier: record.tier,
    amount: record.amount,
    currency: record.currency,
    status: effectiveStatus,
    qris_payload: record.qris_payload,
    qris_image_url: record.qris_image_url,
    payment_url: record.payment_url,
    created_at: record.created_at,
    expires_at: record.expires_at,
    paid_at: record.paid_at,
    unlocked_themes: effectiveStatus === "PAID" ? record.unlocked_themes : null,
    license_token: effectiveStatus === "PAID" ? record.license_token : null,
  });
}
