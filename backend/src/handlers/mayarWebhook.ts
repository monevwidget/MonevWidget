import { signLicensePayload } from "../crypto/ed25519.js";
import { jsonError, jsonResponse } from "../http.js";
import { parseMayarWebhookPayload, verifyMayarWebhookRequest } from "../mayar/webhook.js";
import {
  indexMayarReferences,
  resolveKVStore,
  resolveTransactionByRefs,
  saveTransaction,
} from "../storage/kv.js";
import { getTierDefinition } from "../tiers.js";
import type { Env, LicensePayload, RuntimeDeps, TransactionRecord } from "../types.js";

export async function handleMayarWebhook(
  request: Request,
  env: Env,
  deps: RuntimeDeps = {},
): Promise<Response> {
  const rawBody = await request.text();
  const auth = await verifyMayarWebhookRequest(request, rawBody, env);
  if (!auth.ok) {
    return jsonError(auth.status, auth.status === 500 ? "server_misconfigured" : "unauthorized", auth.error ?? "Unauthorized");
  }

  let parsed;
  try {
    parsed = parseMayarWebhookPayload(rawBody);
  } catch (err) {
    return jsonError(
      400,
      "invalid_webhook_payload",
      err instanceof Error ? err.message : "Invalid payload",
    );
  }

  if (parsed.ignored) {
    return jsonResponse({ ok: true, ignored: true, event: parsed.event }, 200);
  }

  if (!parsed.isPaid) {
    return jsonResponse({ ok: true, ignored: true, event: parsed.event, reason: "not_paid" }, 200);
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

  const existing = await resolveTransactionByRefs(
    kv,
    parsed.directTransactionId,
    parsed.mayarRefs,
  );
  if (!existing) {
    return jsonError(404, "transaction_not_found", "Matching donation transaction not found");
  }

  if (parsed.amount === null || parsed.amount < existing.amount) {
    return jsonError(
      400,
      "amount_mismatch",
      parsed.amount === null
        ? "Missing or invalid payment amount in webhook payload"
        : `Paid amount (${parsed.amount}) is less than expected (${existing.amount})`,
    );
  }

  // Idempotent return if already PAID and license already issued.
  if (existing.status === "PAID" && existing.license_token) {
    return jsonResponse(
      {
        ok: true,
        idempotent: true,
        transaction_id: existing.transaction_id,
        status: existing.status,
        license_token: existing.license_token,
      },
      200,
    );
  }

  const privateKeySecret = env.ED25519_PRIVATE_KEY?.trim();
  if (!privateKeySecret) {
    return jsonError(500, "server_misconfigured", "ED25519_PRIVATE_KEY secret is not configured");
  }

  const tierDef = getTierDefinition(existing.tier);
  if (!tierDef) {
    return jsonError(500, "invalid_transaction_tier", "Stored transaction has unknown tier");
  }

  const nowMs = deps.now ? deps.now() : Date.now();
  const issuedAtIso = new Date(nowMs).toISOString();
  const unlockedThemes = [...tierDef.unlockedThemes];

  const licensePayload: LicensePayload = {
    user_hash: existing.user_hash,
    tier: existing.tier,
    unlocked_themes: unlockedThemes,
    issued_at: issuedAtIso,
  };

  let licenseToken: string;
  try {
    licenseToken = await signLicensePayload(licensePayload, privateKeySecret);
  } catch (err) {
    return jsonError(
      500,
      "signing_error",
      err instanceof Error ? err.message : "Failed to sign license payload",
    );
  }

  const updated: TransactionRecord = {
    ...existing,
    status: "PAID",
    paid_at: issuedAtIso,
    unlocked_themes: unlockedThemes,
    license_token: licenseToken,
  };

  // Persist paid transactions and Mayar reference indices without short TTL so
  // status polling and idempotent webhook retries remain durable beyond 24h.
  await saveTransaction(kv, updated);
  await indexMayarReferences(kv, updated.transaction_id, [
    updated.mayar_id,
    updated.mayar_transaction_id,
  ]);

  return jsonResponse(
    {
      ok: true,
      transaction_id: updated.transaction_id,
      status: updated.status,
      license_token: updated.license_token,
    },
    200,
  );
}
