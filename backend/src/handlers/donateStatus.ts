import { jsonError, jsonResponse } from "../http.js";
import { getTransaction, resolveKVStore } from "../storage/kv.js";
import type { Env, RuntimeDeps, TransactionStatus } from "../types.js";

const SAFE_TX_ID_REGEX = /^[a-zA-Z0-9_-]{8,128}$/;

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

  const record = await getTransaction(kv, txId);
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
