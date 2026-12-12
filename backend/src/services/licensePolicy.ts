import { signLicensePayload } from "../crypto/ed25519.js";
import { getTierDefinition } from "../tiers.js";
import type { Env, LicensePayload, LicensePayloadV2, TransactionRecord } from "../types.js";

/**
 * Offline life of a v2 license. The app renews online long before this passes; it is only the
 * longest a withdrawn license can keep working on a phone that never comes back online.
 */
const DEFAULT_TOKEN_TTL_SECONDS = 30 * 86_400;
const MIN_TOKEN_TTL_SECONDS = 3_600;
const MAX_TOKEN_TTL_SECONDS = 90 * 86_400;

/** Times a license may move to another device through /api/license/restore. Bounds what a leaked recovery reference can do. */
const DEFAULT_MAX_REBINDS = 5;

function parseBoundedInt(input: string | undefined, fallback: number, min: number, max: number): number {
  const parsed = Number.parseInt(input ?? "", 10);
  if (Number.isFinite(parsed) && parsed >= min && parsed <= max) {
    return parsed;
  }
  return fallback;
}

export function parseTokenTtlSeconds(env: Env): number {
  return parseBoundedInt(env.LICENSE_TOKEN_TTL_SECONDS, DEFAULT_TOKEN_TTL_SECONDS, MIN_TOKEN_TTL_SECONDS, MAX_TOKEN_TTL_SECONDS);
}

export function parseMaxRebinds(env: Env): number {
  return parseBoundedInt(env.LICENSE_MAX_REBINDS, DEFAULT_MAX_REBINDS, 0, 100);
}

export function isLicenseV2(payload: LicensePayload): payload is LicensePayloadV2 {
  return "v" in payload && payload.v === 2;
}

/**
 * Signs the license a paid transaction grants right now: bound to the transaction's device when it
 * has one, and byte-for-byte the old v1 shape when it does not (apps older than 0.1.3).
 * Throws when the Worker cannot sign; callers map that to their own error response.
 */
export async function mintLicenseToken(
  record: TransactionRecord,
  env: Env,
  nowMs: number,
): Promise<{ token: string; expires_at: string | null }> {
  const privateKeySecret = env.ED25519_PRIVATE_KEY?.trim();
  if (!privateKeySecret) {
    throw new Error("ED25519_PRIVATE_KEY secret is not configured");
  }
  const tierDef = getTierDefinition(record.tier);
  if (!tierDef) {
    throw new Error("Stored transaction has unknown tier");
  }

  const issuedAtIso = new Date(nowMs).toISOString();
  // Always the tier's current list: a supporter who renews online also picks up themes added to
  // the tier after the donation.
  const claims = {
    user_hash: record.user_hash,
    tier: record.tier,
    unlocked_themes: [...tierDef.unlockedThemes],
    issued_at: issuedAtIso,
  };

  if (!record.device_key) {
    return { token: await signLicensePayload(claims, privateKeySecret), expires_at: null };
  }

  const expiresAtIso = new Date(nowMs + parseTokenTtlSeconds(env) * 1000).toISOString();
  const payload: LicensePayloadV2 = {
    ...claims,
    v: 2,
    tx: record.transaction_id,
    device_key: record.device_key,
    expires_at: expiresAtIso,
  };
  return { token: await signLicensePayload(payload, privateKeySecret), expires_at: expiresAtIso };
}

export type LicenseRecordState = "ok" | "missing" | "unpaid" | "revoked" | "moved";

/**
 * What the stored transaction says about a v2 claim. The record is the source of truth; a token is
 * only a signed statement about it, and that statement can have gone stale.
 */
export function licenseRecordState(
  record: TransactionRecord | null,
  claim: LicensePayloadV2,
): LicenseRecordState {
  if (!record) {
    return "missing";
  }
  if (record.status !== "PAID") {
    return "unpaid";
  }
  if (record.user_hash !== claim.user_hash || record.tier !== claim.tier) {
    return "missing";
  }
  if (record.revoked_at) {
    return "revoked";
  }
  if (record.device_key !== claim.device_key) {
    return "moved";
  }
  return "ok";
}

/** The HTTP answer for a claim the record does not back. 410 tells the app to drop the license rather than retry. */
export function licenseStateError(state: Exclude<LicenseRecordState, "ok">): {
  status: number;
  error: string;
  message: string;
} {
  if (state === "moved") {
    return {
      status: 410,
      error: "license_moved",
      message: "License ini sudah dipindahkan ke perangkat lain.",
    };
  }
  return {
    status: 410,
    error: "license_revoked",
    message: "Lisensi ini sudah tidak berlaku.",
  };
}
