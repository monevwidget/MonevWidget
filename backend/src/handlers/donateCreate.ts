import { jsonError, jsonResponse } from "../http.js";
import { createMayarPayment, MayarApiError } from "../mayar/client.js";
import {
  indexMayarReferences,
  resolveKVStore,
  saveTransaction,
} from "../storage/kv.js";
import { getTierDefinition, normalizeUserHash } from "../tiers.js";
import type { Env, RuntimeDeps, TransactionRecord } from "../types.js";

const DEFAULT_PAYMENT_TTL_SECONDS = 3600;
const PENDING_KV_RETENTION_SECONDS = 86400;

function parsePaymentTtlSeconds(env: Env): number {
  const parsed = Number.parseInt(env.PAYMENT_TTL_SECONDS ?? "", 10);
  if (Number.isFinite(parsed) && parsed >= 60 && parsed <= 86400) {
    return parsed;
  }
  return DEFAULT_PAYMENT_TTL_SECONDS;
}

export async function handleDonateCreate(
  request: Request,
  env: Env,
  deps: RuntimeDeps = {},
): Promise<Response> {
  let body: Record<string, unknown>;
  try {
    const parsed = await request.json();
    if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
      return jsonError(400, "invalid_request", "Request body must be a JSON object");
    }
    body = parsed as Record<string, unknown>;
  } catch {
    return jsonError(400, "invalid_json", "Invalid JSON body");
  }

  const userHash = normalizeUserHash(body.user_hash);
  if (!userHash) {
    return jsonError(
      400,
      "invalid_user_hash",
      "user_hash must be a valid 16-128 character SHA-256 hash string",
    );
  }

  const tierDef = getTierDefinition(body.tier);
  if (!tierDef) {
    return jsonError(
      400,
      "invalid_tier",
      "tier must be one of: esteh_5k, kopi_10k, paket_25k",
    );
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

  const nowMs = deps.now ? deps.now() : Date.now();
  const createdAtIso = new Date(nowMs).toISOString();
  const ttlSeconds = parsePaymentTtlSeconds(env);
  const fallbackExpiresAtIso = new Date(nowMs + ttlSeconds * 1000).toISOString();
  const transactionId = deps.uuid ? deps.uuid() : crypto.randomUUID();

  let mayarResult;
  try {
    mayarResult = await createMayarPayment(
      {
        transactionId,
        userHash,
        tier: tierDef,
        expiresAtIso: fallbackExpiresAtIso,
      },
      env,
      deps.fetchImpl,
    );
  } catch (err) {
    if (err instanceof MayarApiError) {
      return jsonError(err.statusCode, "mayar_error", err.message);
    }
    return jsonError(502, "mayar_error", "Unexpected error communicating with Mayar");
  }

  const record: TransactionRecord = {
    transaction_id: transactionId,
    user_hash: userHash,
    tier: tierDef.id,
    amount: tierDef.amountIdr,
    currency: "IDR",
    status: "PENDING",
    mayar_id: mayarResult.mayarId,
    mayar_transaction_id: mayarResult.mayarTransactionId,
    qris_payload: mayarResult.qrisPayload,
    qris_image_url: mayarResult.qrisImageUrl,
    payment_url: mayarResult.paymentUrl,
    created_at: createdAtIso,
    expires_at: mayarResult.expiresAt,
    paid_at: null,
    unlocked_themes: null,
    license_token: null,
  };

  await saveTransaction(kv, record, PENDING_KV_RETENTION_SECONDS);
  await indexMayarReferences(
    kv,
    transactionId,
    [mayarResult.mayarId, mayarResult.mayarTransactionId],
    PENDING_KV_RETENTION_SECONDS,
  );

  return jsonResponse(
    {
      transaction_id: record.transaction_id,
      mayar_id: record.mayar_id,
      mayar_transaction_id: record.mayar_transaction_id,
      tier: record.tier,
      amount: record.amount,
      currency: record.currency,
      status: record.status,
      qris_payload: record.qris_payload,
      qris_image_url: record.qris_image_url,
      payment_url: record.payment_url,
      expires_at: record.expires_at,
    },
    201,
  );
}
