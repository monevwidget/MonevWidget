import {
  deviceProofMessage,
  normalizeDeviceKey,
  parseProofTimestamp,
  verifyDeviceProof,
} from "../crypto/deviceKey.js";
import { verifyLicenseToken } from "../crypto/ed25519.js";
import { jsonError, jsonResponse } from "../http.js";
import { enforceRateLimit } from "../rateLimit.js";
import { getTransaction, resolveKVStore, resolveTransactionByRefs, saveTransaction } from "../storage/kv.js";
import { normalizeUserHash } from "../tiers.js";
import {
  isLicenseV2,
  licenseRecordState,
  licenseStateError,
  mintLicenseToken,
  parseMaxRebinds,
} from "../services/licensePolicy.js";
import type { Env, LicensePayload, RuntimeDeps } from "../types.js";

type JsonBody = Record<string, unknown>;
type Minted = { token: string; expires_at: string | null };

const RATE_LIMITED_MESSAGE = "Terlalu banyak permintaan. Tunggu 1 menit lalu coba lagi.";
const MISCONFIGURED_MESSAGE = "License signing is not configured on this Worker";

async function readJsonBody(request: Request): Promise<JsonBody | Response> {
  try {
    const parsed = await request.json();
    if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
      return jsonError(400, "invalid_request", "Request body must be a JSON object");
    }
    return parsed as JsonBody;
  } catch {
    return jsonError(400, "invalid_json", "Invalid JSON body");
  }
}

async function storageFor(env: Env, deps: RuntimeDeps): Promise<ReturnType<typeof resolveKVStore> | Response> {
  try {
    return resolveKVStore(env.DONATIONS_KV, deps.kv);
  } catch (err) {
    return jsonError(500, "server_misconfigured", err instanceof Error ? err.message : "KV storage unavailable");
  }
}

async function mint(
  record: Parameters<typeof mintLicenseToken>[0],
  env: Env,
  nowMs: number,
): Promise<Minted | Response> {
  try {
    return await mintLicenseToken(record, env, nowMs);
  } catch {
    return jsonError(500, "server_misconfigured", MISCONFIGURED_MESSAGE);
  }
}

/** Reads the license the request presents: the error response, or its claims. */
async function readLicense(
  env: Env,
  token: unknown,
): Promise<{ payload: LicensePayload } | Response> {
  if (typeof token !== "string" || token.length === 0 || token.length > 4096) {
    return jsonError(400, "invalid_license", "license_token is missing or malformed");
  }
  const publicKey = env.ED25519_PUBLIC_KEY?.trim();
  if (!publicKey) {
    return jsonError(500, "server_misconfigured", MISCONFIGURED_MESSAGE);
  }
  let payload;
  try {
    payload = await verifyLicenseToken(token.trim(), publicKey);
  } catch {
    payload = null;
  }
  if (!payload) {
    return jsonError(400, "invalid_license", "license_token did not verify");
  }
  return { payload };
}

/** A fresh license for a device that still holds the key its transaction is bound to. Costs no KV write. */
async function handleRefresh(request: Request, env: Env, deps: RuntimeDeps): Promise<Response> {
  const limited = await enforceRateLimit(request, env, deps, "license:refresh", RATE_LIMITED_MESSAGE);
  if (limited) {
    return limited;
  }
  const body = await readJsonBody(request);
  if (body instanceof Response) {
    return body;
  }

  // The signature is checked before anything touches storage, so junk never costs a read.
  const license = await readLicense(env, body.license_token);
  if (license instanceof Response) {
    return license;
  }
  if (!isLicenseV2(license.payload)) {
    // A v1 license has no expiry and no device, so there is nothing to renew.
    return jsonResponse({ legacy: true, license_token: null, expires_at: null });
  }
  const payload = license.payload;

  const nowMs = deps.now ? deps.now() : Date.now();
  const ts = parseProofTimestamp(body.ts, nowMs);
  if (ts === null) {
    return jsonError(400, "stale_proof", "ts must be the current epoch milliseconds");
  }
  const proved = await verifyDeviceProof(
    payload.device_key,
    deviceProofMessage("refresh", payload.tx, String(ts)),
    body.sig,
  );
  if (!proved) {
    return jsonError(403, "invalid_device_proof", "sig does not prove possession of the license's device key");
  }

  const kv = await storageFor(env, deps);
  if (kv instanceof Response) {
    return kv;
  }

  // The record decides, not the token: this is where a refund or a move to another phone lands.
  const record = await getTransaction(kv, payload.tx);
  const state = licenseRecordState(record, payload);
  if (state !== "ok" || !record) {
    const failure = licenseStateError(state === "ok" ? "missing" : state);
    return jsonError(failure.status, failure.error, failure.message);
  }

  const minted = await mint(record, env, nowMs);
  if (minted instanceof Response) {
    return minted;
  }
  return jsonResponse({ legacy: false, license_token: minted.token, expires_at: minted.expires_at });
}

/**
 * Moves a paid license to the calling device: the recovery path after a reinstall or a new phone.
 * The caller must show three things: the payment's own reference (recovery code or Mayar
 * transaction id), the participant the license was issued to, and the private half of the device
 * key it asks to be bound to. One KV write.
 */
async function handleRestore(request: Request, env: Env, deps: RuntimeDeps): Promise<Response> {
  const limited = await enforceRateLimit(request, env, deps, "license:restore", RATE_LIMITED_MESSAGE);
  if (limited) {
    return limited;
  }
  const body = await readJsonBody(request);
  if (body instanceof Response) {
    return body;
  }

  const userHash = normalizeUserHash(body.user_hash);
  if (!userHash) {
    return jsonError(
      400,
      "invalid_user_hash",
      "user_hash must be a valid 16-128 character SHA-256 hash string",
    );
  }
  const deviceKey = normalizeDeviceKey(body.device_key);
  if (!deviceKey) {
    return jsonError(
      400,
      "invalid_device_key",
      "device_key must be the base64url uncompressed P-256 point of the device's license key",
    );
  }
  const reference = typeof body.reference === "string" ? body.reference.trim() : "";
  // No colon, because the reference is signed inside a colon-separated message.
  if (!/^[\x21-\x7e]{4,128}$/.test(reference) || reference.includes(":")) {
    return jsonError(
      400,
      "invalid_reference",
      "reference must be the recovery code or the Mayar transaction id",
    );
  }
  const nowMs = deps.now ? deps.now() : Date.now();
  const ts = parseProofTimestamp(body.ts, nowMs);
  if (ts === null) {
    return jsonError(400, "stale_proof", "ts must be the current epoch milliseconds");
  }

  // The proof names the reference the caller typed, so it is checked before the lookup: junk never
  // costs a read. The caller cannot sign with the transaction id, which it does not know yet.
  const proved = await verifyDeviceProof(
    deviceKey,
    deviceProofMessage("restore", reference, String(ts)),
    body.sig,
  );
  if (!proved) {
    return jsonError(403, "invalid_device_proof", "sig does not prove possession of device_key");
  }

  const kv = await storageFor(env, deps);
  if (kv instanceof Response) {
    return kv;
  }

  // The reference is tried as our transaction id first and as a Mayar id second, so one field accepts both.
  const record = await resolveTransactionByRefs(kv, reference, [reference]);
  if (!record) {
    return jsonError(404, "license_not_found", "Transaksi tidak ditemukan. Periksa kodenya lagi.");
  }
  if (record.user_hash !== userHash) {
    return jsonError(403, "license_not_owned", "Donasi ini tercatat untuk akun MagangHub lain.");
  }
  if (record.status !== "PAID" || !record.license_token) {
    return jsonError(409, "not_paid", "Transaksi ini belum dibayar.");
  }
  if (record.revoked_at) {
    const failure = licenseStateError("revoked");
    return jsonError(failure.status, failure.error, failure.message);
  }

  // Asking for the device already bound costs neither a write nor one of the moves.
  if (record.device_key === deviceKey) {
    const minted = await mint(record, env, nowMs);
    if (minted instanceof Response) {
      return minted;
    }
    return jsonResponse({ license_token: minted.token, expires_at: minted.expires_at });
  }

  if ((record.rebind_count ?? 0) >= parseMaxRebinds(env)) {
    // 409, not 429: waiting does not help, the license itself has used up its moves.
    return jsonError(409, "rebind_limit_reached", "Lisensi ini sudah sering dipindahkan. Hubungi admin.");
  }

  const updated = { ...record, device_key: deviceKey, rebind_count: (record.rebind_count ?? 0) + 1 };
  const minted = await mint(updated, env, nowMs);
  if (minted instanceof Response) {
    return minted;
  }
  await saveTransaction(kv, updated);
  return jsonResponse({ license_token: minted.token, expires_at: minted.expires_at });
}

/** Routes `/api/license/*`. Method checks live in the router. */
export async function handleLicenseRoute(
  request: Request,
  env: Env,
  deps: RuntimeDeps,
  path: string,
): Promise<Response> {
  return path === "/api/license/refresh"
    ? handleRefresh(request, env, deps)
    : handleRestore(request, env, deps);
}
