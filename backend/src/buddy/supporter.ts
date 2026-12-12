import {
  deviceProofMessage,
  parseProofTimestamp,
  verifyDeviceProof,
} from "../crypto/deviceKey.js";
import { verifyLicenseToken } from "../crypto/ed25519.js";
import { getTransaction } from "../storage/kv.js";
import { licenseRecordState, licenseStateError, isLicenseV2 } from "../services/licensePolicy.js";
import type { Env, KVStore } from "../types.js";

export type SupporterVerdict =
  | { supporter: true }
  | { supporter: false; status: number; error: string; message: string };

const NOT_A_LICENSE = {
  supporter: false,
  status: 400,
  error: "invalid_license",
  message: "license_token did not verify",
} as const;

/**
 * Whether a license makes its holder a supporter.
 *
 * - A v1 license (apps before 0.1.3) counts on its signature alone, exactly as it always has. Those
 *   licenses name no device, so there is nothing more to show.
 * - A v2 license must also prove, in the same request, that the caller holds the private half of the
 *   device key inside it, and the transaction it was issued from must still say the license is valid.
 *   A copied v2 token is therefore worth nothing on another phone, and a refunded or moved license
 *   stops counting here as well.
 *
 * `ED25519_PUBLIC_KEY` is not secret and lives in `[vars]`. When it is missing the answer is always
 * false, so a misconfigured Worker falls back to the free friend cap instead of granting it to everyone.
 */
export async function checkSupporterLicense(
  env: Env,
  kv: KVStore | null,
  token: unknown,
  proof: { device_ts?: unknown; device_sig?: unknown },
  nowMs: number,
): Promise<SupporterVerdict> {
  if (typeof token !== "string" || token.trim() === "") {
    return NOT_A_LICENSE;
  }
  const publicKey = env.ED25519_PUBLIC_KEY?.trim();
  if (!publicKey) {
    return NOT_A_LICENSE;
  }
  let payload;
  try {
    payload = await verifyLicenseToken(token.trim(), publicKey);
  } catch {
    payload = null;
  }
  if (!payload) {
    return NOT_A_LICENSE;
  }
  if (!isLicenseV2(payload)) {
    return { supporter: true };
  }

  if (proof.device_ts === undefined || proof.device_sig === undefined) {
    return {
      supporter: false,
      status: 400,
      error: "device_proof_required",
      message: "A v2 license must be presented with device_ts and device_sig",
    };
  }
  const ts = parseProofTimestamp(proof.device_ts, nowMs);
  if (ts === null) {
    return { supporter: false, status: 400, error: "stale_proof", message: "device_ts is not current" };
  }
  const proved = await verifyDeviceProof(
    payload.device_key,
    deviceProofMessage("buddy", payload.tx, String(ts)),
    proof.device_sig,
  );
  if (!proved) {
    return {
      supporter: false,
      status: 403,
      error: "invalid_device_proof",
      message: "device_sig does not prove possession of the license's device key",
    };
  }
  if (!kv) {
    return NOT_A_LICENSE;
  }
  const state = licenseRecordState(await getTransaction(kv, payload.tx), payload);
  if (state !== "ok") {
    return { supporter: false, ...licenseStateError(state) };
  }
  return { supporter: true };
}
