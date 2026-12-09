import { jsonError, jsonResponse } from "../http.js";
import { checkMayarPaymentStatus } from "../mayar/client.js";
import { parseMayarWebhookPayload, verifyMayarWebhookRequest } from "../mayar/webhook.js";
import { fulfillPaidTransaction } from "../services/fulfillment.js";
import { resolveKVStore, resolveTransactionByRefs } from "../storage/kv.js";
import type { Env, RuntimeDeps } from "../types.js";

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

  // Idempotent return if already PAID and license already issued (no provider call needed).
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

  // Fail-closed evidence gate (webhook-safety.md): the webhook is a notification,
  // not proof of payment. Confirm the official transaction status with Mayar.
  if (env.MAYAR_API_KEY?.trim() && existing.mayar_transaction_id) {
    const verification = await checkMayarPaymentStatus(existing, env, deps.fetchImpl);
    if (verification.state !== "paid") {
      if (verification.reason === "amount_mismatch") {
        return jsonError(
          400,
          "amount_mismatch",
          `Mayar reports paid amount (${verification.amount ?? "unknown"}) below expected (${existing.amount})`,
        );
      }
      if (verification.reason === "transaction_mismatch") {
        return jsonError(400, "transaction_mismatch", "Mayar transaction does not belong to this donation");
      }
      if (verification.state === "unavailable") {
        // Non-2xx so Mayar retries the delivery once the provider read succeeds.
        return jsonError(503, "verification_unavailable", "Could not confirm payment status with Mayar");
      }
      return jsonError(
        409,
        "payment_not_confirmed",
        `Mayar transaction status is '${verification.state}', not paid`,
      );
    }
  }

  const nowMs = deps.now ? deps.now() : Date.now();
  const result = await fulfillPaidTransaction(kv, existing, env, nowMs);
  if (!result.ok) {
    return jsonError(result.status, result.error, result.message);
  }

  return jsonResponse(
    {
      ok: true,
      ...(result.idempotent ? { idempotent: true } : {}),
      transaction_id: result.record.transaction_id,
      status: result.record.status,
      license_token: result.record.license_token,
    },
    200,
  );
}
