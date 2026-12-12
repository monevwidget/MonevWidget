import { jsonError, jsonResponse } from "../http.js";
import { createMayarPayment, MayarApiError } from "../mayar/client.js";
import { enforceRateLimit } from "../rateLimit.js";
import {
  dailyQuotaKey,
  dailyQuotaTtlSeconds,
  findReusablePending,
  indexMayarReferences,
  resolveKVStore,
  saveTransaction,
  setPendingIndex,
} from "../storage/kv.js";
import { getTierDefinition, normalizeUserHash } from "../tiers.js";
import type { Env, RuntimeDeps, TransactionRecord } from "../types.js";
import { normalizeDeviceKey } from "../crypto/deviceKey.js";

const DEFAULT_PAYMENT_TTL_SECONDS = 3600;
const DEFAULT_MAX_DAILY_CREATES = 150;
const PENDING_KV_RETENTION_SECONDS = 86400;
const RATE_LIMITED_MESSAGE =
  "Terlalu banyak permintaan dari jaringan ini. Tunggu 1 menit lalu coba lagi.";
const DAILY_QUOTA_MESSAGE =
  "Kuota pembuatan invoice untuk hari ini sudah habis. Coba lagi besok.";

function parsePaymentTtlSeconds(env: Env): number {
  const parsed = Number.parseInt(env.PAYMENT_TTL_SECONDS ?? "", 10);
  if (Number.isFinite(parsed) && parsed >= 60 && parsed <= 86400) {
    return parsed;
  }
  return DEFAULT_PAYMENT_TTL_SECONDS;
}

function parseMaxDailyCreates(env: Env): number {
  const parsed = Number.parseInt(env.MAX_DAILY_DONATION_CREATES ?? "", 10);
  if (Number.isFinite(parsed) && parsed >= 1) {
    return parsed;
  }
  return DEFAULT_MAX_DAILY_CREATES;
}

function orderBody(record: TransactionRecord, reused: boolean) {
  return {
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
    reused,
  };
}

export async function handleDonateCreate(
  request: Request,
  env: Env,
  deps: RuntimeDeps = {},
): Promise<Response> {
  // Counted before anything is parsed or stored: one invoice per tap is cheap for a donor and expensive for a spammer.
  const limited = await enforceRateLimit(request, env, deps, "donate:create", RATE_LIMITED_MESSAGE);
  if (limited) {
    return limited;
  }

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

  let deviceKey: string | null = null;
  if (body.device_key !== undefined && body.device_key !== null && body.device_key !== "") {
    // Only a point on the curve is stored, so a license can never be bound to a key nobody holds.
    deviceKey = normalizeDeviceKey(body.device_key);
    if (!deviceKey) {
      return jsonError(
        400,
        "invalid_device_key",
        "device_key must be the base64url uncompressed P-256 point of the device's license key",
      );
    }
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

  // A donor who closes the sheet and comes back gets the invoice they already have: no second Mayar
  // payment, no KV write, and none of Mayar's duplicate-create rejections. It also works while the day
  // is sold out, because handing back an existing invoice costs nothing.
  const reusable = await findReusablePending(kv, userHash, tierDef.id, nowMs, deviceKey);
  if (reusable) {
    return jsonResponse(orderBody(reusable, true), 200);
  }

  // The limiter caps the speed, this caps the day: the Free plan allows 1,000 KV writes a day and an
  // invoice costs five, so a slow flood must not be able to empty the budget for real donors.
  const quotaKey = dailyQuotaKey(nowMs);
  const usedToday = Number.parseInt((await kv.get(quotaKey)) ?? "", 10) || 0;
  if (usedToday >= parseMaxDailyCreates(env)) {
    const response = jsonError(429, "daily_quota_exceeded", DAILY_QUOTA_MESSAGE);
    response.headers.set("Retry-After", String(dailyQuotaTtlSeconds(nowMs) - 3600));
    return response;
  }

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
    device_key: deviceKey,
  };

  await saveTransaction(kv, record, PENDING_KV_RETENTION_SECONDS);
  await indexMayarReferences(
    kv,
    transactionId,
    [mayarResult.mayarId, mayarResult.mayarTransactionId],
    PENDING_KV_RETENTION_SECONDS,
  );
  await setPendingIndex(kv, userHash, tierDef.id, transactionId, ttlSeconds, deviceKey);
  await kv.put(quotaKey, String(usedToday + 1), { expirationTtl: dailyQuotaTtlSeconds(nowMs) });

  return jsonResponse(orderBody(record, false), 201);
}
