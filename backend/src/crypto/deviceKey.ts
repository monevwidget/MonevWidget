/**
 * Device proofs for v2 licenses: ECDSA over P-256, the curve every Android Keystore can generate.
 *
 * - A device key is the 64-byte uncompressed point `x || y`, base64url without padding.
 * - A proof is a signature over a domain-separated message, sent as the 64-byte `r || s` form
 *   (IEEE P1363) rather than DER, so nothing here parses ASN.1. Android KeyStore signs in DER;
 *   the app converts before sending.
 * - The purpose and the transaction are part of the signed text, so a proof minted for one
 *   endpoint is worthless on another.
 */

const textEncoder = new TextEncoder();

/** Signed by both parties, so a future v3 cannot be confused with these proofs. */
export const DEVICE_PROOF_CONTEXT = "monevwidget-license-v2";

/** How far a proof timestamp may sit from the Worker's clock. Phones drift; five minutes is generous. */
export const DEVICE_PROOF_MAX_SKEW_MS = 5 * 60_000;

/** NIST P-256 field prime and curve parameter `b` (`y² = x³ - 3x + b`). */
const P256_P = 2n ** 256n - 2n ** 224n + 2n ** 192n + 2n ** 96n - 1n;
const P256_B = 0x5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604bn;

/** ASN.1 DER SubjectPublicKeyInfo header for `id-ecPublicKey` / `secp256r1`, 26 bytes. What follows is the BIT STRING: `0x04` (uncompressed point), then `x || y`. */
const SPKI_P256_PREFIX = Uint8Array.from([
  0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2a, 0x86, 0x48, 0xce, 0x3d, 0x02, 0x01, 0x06, 0x08, 0x2a,
  0x86, 0x48, 0xce, 0x3d, 0x03, 0x01, 0x07, 0x03, 0x42, 0x00,
]);
const UNCOMPRESSED_POINT_MARKER = 0x04;

function decodeBase64Url(input: string): Uint8Array | null {
  if (!/^[A-Za-z0-9_-]+$/.test(input)) {
    return null;
  }
  try {
    const binary = atob(input.replace(/-/g, "+").replace(/_/g, "/"));
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i += 1) {
      bytes[i] = binary.charCodeAt(i);
    }
    return bytes;
  } catch {
    return null;
  }
}

function bytesToBase64Url(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i += 1) {
    binary += String.fromCharCode(bytes[i]!);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function bytesToBigInt(bytes: Uint8Array): bigint {
  let out = 0n;
  for (const byte of bytes) {
    out = (out << 8n) | BigInt(byte);
  }
  return out;
}

/** True when `bytes` is a 64-byte encoding of a point on P-256. Checked here rather than left to `importKey`, because the runtimes do not agree on rejecting bad points. */
export function isP256Point(bytes: Uint8Array): boolean {
  if (bytes.length !== 64) {
    return false;
  }
  const x = bytesToBigInt(bytes.subarray(0, 32));
  const y = bytesToBigInt(bytes.subarray(32, 64));
  if (x >= P256_P || y >= P256_P) {
    return false;
  }
  return (y * y - (x * x * x - 3n * x + P256_B)) % P256_P === 0n;
}

/** The device key in its canonical spelling, or null when it is not a P-256 point. */
export function normalizeDeviceKey(input: unknown): string | null {
  if (typeof input !== "string" || input.length === 0 || input.length > 128) {
    return null;
  }
  const bytes = decodeBase64Url(input);
  if (!bytes || !isP256Point(bytes)) {
    return null;
  }
  return bytesToBase64Url(bytes);
}

/** The exact UTF-8 text a device signs. `parts` must be free of `:`. */
export function deviceProofMessage(purpose: string, transactionId: string, ...parts: string[]): string {
  return [DEVICE_PROOF_CONTEXT, purpose, transactionId, ...parts].join(":");
}

/**
 * The timestamp of a proof, in epoch milliseconds, or null when it is absent, not an integer or
 * outside the allowed window. Freshness is what stops a captured proof from being replayed later.
 */
export function parseProofTimestamp(input: unknown, nowMs: number): number | null {
  if (typeof input !== "number" || !Number.isSafeInteger(input)) {
    return null;
  }
  if (Math.abs(nowMs - input) > DEVICE_PROOF_MAX_SKEW_MS) {
    return null;
  }
  return input;
}

async function importDeviceKey(deviceKey: string): Promise<CryptoKey | null> {
  const point = decodeBase64Url(deviceKey);
  if (!point) {
    return null;
  }
  const spki = new Uint8Array(SPKI_P256_PREFIX.length + 1 + point.length);
  spki.set(SPKI_P256_PREFIX, 0);
  spki[SPKI_P256_PREFIX.length] = UNCOMPRESSED_POINT_MARKER;
  spki.set(point, SPKI_P256_PREFIX.length + 1);
  try {
    return await crypto.subtle.importKey(
      "spki",
      spki.buffer as ArrayBuffer,
      { name: "ECDSA", namedCurve: "P-256" },
      false,
      ["verify"],
    );
  } catch {
    return null;
  }
}

/** Verifies a 64-byte `r || s` signature over `message`. Never throws. */
export async function verifyDeviceProof(
  deviceKey: string,
  message: string,
  signatureInput: unknown,
): Promise<boolean> {
  if (typeof signatureInput !== "string" || signatureInput.length > 256) {
    return false;
  }
  const signature = decodeBase64Url(signatureInput);
  if (!signature || signature.length !== 64) {
    return false;
  }
  const key = await importDeviceKey(deviceKey);
  if (!key) {
    return false;
  }
  const data = textEncoder.encode(message);
  try {
    return await crypto.subtle.verify(
      { name: "ECDSA", hash: "SHA-256" },
      key,
      signature.buffer as ArrayBuffer,
      data.buffer as ArrayBuffer,
    );
  } catch {
    return false;
  }
}
