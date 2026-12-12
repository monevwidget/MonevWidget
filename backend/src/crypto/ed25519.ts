import { normalizeDeviceKey } from "./deviceKey.js";
import type { LicensePayload, LicensePayloadV1 } from "../types.js";
import { getTierDefinition } from "../tiers.js";

/**
 * ASN.1 DER SubjectPublicKeyInfo header for Ed25519 (OID 1.3.101.112), 12 bytes.
 * Full SPKI DER public key = SPKI_ED25519_PREFIX (12 bytes) || rawPublicKey (32 bytes) = 44 bytes.
 */
export const SPKI_ED25519_PREFIX = new Uint8Array([
  0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00,
]);

/**
 * ASN.1 DER PrivateKeyInfo (PKCS#8 v1) header for Ed25519, 16 bytes.
 * Full PKCS#8 DER private key = PKCS8_ED25519_PREFIX (16 bytes) || seed (32 bytes) = 48 bytes.
 */
export const PKCS8_ED25519_PREFIX = new Uint8Array([
  0x30, 0x2e, 0x02, 0x01, 0x00, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x04, 0x22, 0x04, 0x20,
]);

const textEncoder = new TextEncoder();
const textDecoder = new TextDecoder();

export function bytesToBase64(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i += 1) {
    binary += String.fromCharCode(bytes[i]!);
  }
  return btoa(binary);
}

export function base64ToBytes(input: string): Uint8Array {
  const normalized = input.replace(/-/g, "+").replace(/_/g, "/").replace(/\s+/g, "");
  const padded =
    normalized.length % 4 === 0
      ? normalized
      : normalized + "=".repeat(4 - (normalized.length % 4));
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

export function bytesToBase64Url(bytes: Uint8Array): string {
  return bytesToBase64(bytes).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

export function base64UrlToBytes(input: string): Uint8Array {
  if (!/^[A-Za-z0-9_-]+$/.test(input)) {
    throw new Error("Invalid base64url segment");
  }
  return base64ToBytes(input);
}

export function hexToBytes(hex: string): Uint8Array {
  const cleaned = hex.trim();
  if (!/^[0-9a-fA-F]+$/.test(cleaned) || cleaned.length % 2 !== 0) {
    throw new Error("Invalid hex input");
  }
  const out = new Uint8Array(cleaned.length / 2);
  for (let i = 0; i < out.length; i += 1) {
    out[i] = Number.parseInt(cleaned.slice(i * 2, i * 2 + 2), 16);
  }
  return out;
}

export function bytesToHex(bytes: Uint8Array): string {
  let out = "";
  for (let i = 0; i < bytes.length; i += 1) {
    out += bytes[i]!.toString(16).padStart(2, "0");
  }
  return out;
}

function concatBytes(a: Uint8Array, b: Uint8Array): Uint8Array {
  const combined = new Uint8Array(a.length + b.length);
  combined.set(a, 0);
  combined.set(b, a.length);
  return combined;
}

function toArrayBuffer(bytes: Uint8Array): ArrayBuffer {
  return bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength) as ArrayBuffer;
}

function stripPemHeaders(pem: string): string {
  return pem
    .replace(/-----BEGIN [A-Z0-9 ]+-----/g, "")
    .replace(/-----END [A-Z0-9 ]+-----/g, "")
    .replace(/\s+/g, "");
}

function decodeKeyBytes(rawInput: string): Uint8Array {
  const trimmed = rawInput.trim();
  if (/^[0-9a-fA-F]{64}$/.test(trimmed) || /^[0-9a-fA-F]{88}$/.test(trimmed) || /^[0-9a-fA-F]{96}$/.test(trimmed)) {
    return hexToBytes(trimmed);
  }
  const stripped = trimmed.includes("-----BEGIN") ? stripPemHeaders(trimmed) : trimmed;
  return base64ToBytes(stripped);
}

/**
 * Imports an Ed25519 private key from Worker secret (`ED25519_PRIVATE_KEY`).
 * Accepts:
 * - PKCS#8 DER encoded as base64 / base64url / PEM (`-----BEGIN PRIVATE KEY-----`)
 * - Raw 32-byte Ed25519 private seed encoded as base64 / base64url / hex (wrapped into PKCS#8)
 * - JWK JSON string (`{ "kty": "OKP", "crv": "Ed25519", "d": "...", "x": "..." }`)
 */
export async function importEd25519PrivateKey(secret: string): Promise<CryptoKey> {
  const trimmed = secret.trim();
  if (!trimmed) {
    throw new Error("ED25519_PRIVATE_KEY is empty");
  }

  if (trimmed.startsWith("{")) {
    const jwk = JSON.parse(trimmed) as JsonWebKey;
    return crypto.subtle.importKey("jwk", jwk, { name: "Ed25519" }, false, ["sign"]);
  }

  const decoded = decodeKeyBytes(trimmed);
  const pkcs8Bytes =
    decoded.length === 32 ? concatBytes(PKCS8_ED25519_PREFIX, decoded) : decoded;

  return crypto.subtle.importKey("pkcs8", toArrayBuffer(pkcs8Bytes), { name: "Ed25519" }, false, [
    "sign",
  ]);
}

/**
 * Imports an Ed25519 public key for verification.
 * Accepts:
 * - SPKI DER (44 bytes) as base64 / base64url / PEM (`-----BEGIN PUBLIC KEY-----`)
 * - Raw 32-byte public key as base64 / base64url / hex (wrapped into 44-byte SPKI DER)
 * - JWK JSON string
 */
export async function importEd25519PublicKey(publicKeyInput: string): Promise<CryptoKey> {
  const trimmed = publicKeyInput.trim();
  if (!trimmed) {
    throw new Error("Ed25519 public key is empty");
  }

  if (trimmed.startsWith("{")) {
    const jwk = JSON.parse(trimmed) as JsonWebKey;
    return crypto.subtle.importKey("jwk", jwk, { name: "Ed25519" }, false, ["verify"]);
  }

  const decoded = decodeKeyBytes(trimmed);
  const spkiBytes = decoded.length === 32 ? concatBytes(SPKI_ED25519_PREFIX, decoded) : decoded;

  return crypto.subtle.importKey("spki", toArrayBuffer(spkiBytes), { name: "Ed25519" }, false, [
    "verify",
  ]);
}

/**
 * Signs a LicensePayload into compact `<base64url(payloadJson)>.<base64url(ed25519Signature)>`.
 * The cryptographic signature covers the exact US-ASCII/UTF-8 bytes of `<base64url(payloadJson)>`.
 */
export async function signLicensePayload(
  payload: LicensePayload,
  privateKeySecret: string,
): Promise<string> {
  const privateKey = await importEd25519PrivateKey(privateKeySecret);
  const payloadJson = JSON.stringify(payload);
  const payloadB64u = bytesToBase64Url(textEncoder.encode(payloadJson));
  const signingInput = textEncoder.encode(payloadB64u);
  const signatureBuffer = await crypto.subtle.sign(
    { name: "Ed25519" },
    privateKey,
    toArrayBuffer(signingInput),
  );
  const signatureB64u = bytesToBase64Url(new Uint8Array(signatureBuffer));
  return `${payloadB64u}.${signatureB64u}`;
}

export async function verifyLicenseToken(
  token: string,
  publicKeyInput: string,
): Promise<LicensePayload | null> {
  const parts = token.split(".");
  if (parts.length !== 2) {
    return null;
  }
  const [payloadB64u, signatureB64u] = parts;
  if (!payloadB64u || !signatureB64u) {
    return null;
  }

  try {
    const signatureBytes = base64UrlToBytes(signatureB64u);
    if (signatureBytes.length !== 64) {
      return null;
    }

    const publicKey = await importEd25519PublicKey(publicKeyInput);
    const signingInput = textEncoder.encode(payloadB64u);
    const valid = await crypto.subtle.verify(
      { name: "Ed25519" },
      publicKey,
      toArrayBuffer(signatureBytes),
      toArrayBuffer(signingInput),
    );
    if (!valid) {
      return null;
    }

    const payloadBytes = base64UrlToBytes(payloadB64u);
    const parsed = JSON.parse(textDecoder.decode(payloadBytes)) as Record<string, unknown>;

    if (
      typeof parsed.user_hash !== "string" ||
      !getTierDefinition(parsed.tier) ||
      !Array.isArray(parsed.unlocked_themes) ||
      !parsed.unlocked_themes.every((item) => typeof item === "string") ||
      typeof parsed.issued_at !== "string"
    ) {
      return null;
    }

    const claims = {
      user_hash: parsed.user_hash,
      tier: parsed.tier as LicensePayloadV1["tier"],
      unlocked_themes: parsed.unlocked_themes as string[],
      issued_at: parsed.issued_at,
    };

    // No `v` is a v1 license, the shape every released app before 0.1.3 issued and still accepts.
    if (parsed.v === undefined) {
      return claims;
    }

    // Anything else is a v2 claim or nothing. A version this Worker does not know is rejected, never
    // read as v1: that would strip the device binding and the expiry from a newer token.
    const transactionId = parsed.tx;
    const deviceKey = normalizeDeviceKey(parsed.device_key);
    if (
      parsed.v !== 2 ||
      typeof transactionId !== "string" ||
      !/^[a-zA-Z0-9_-]{8,128}$/.test(transactionId) ||
      !deviceKey ||
      typeof parsed.expires_at !== "string" ||
      Number.isNaN(Date.parse(parsed.expires_at))
    ) {
      return null;
    }
    return {
      ...claims,
      v: 2,
      tx: transactionId,
      device_key: deviceKey,
      expires_at: parsed.expires_at,
    };
  } catch {
    return null;
  }
}

export function extractRawPublicKeyFromSpki(spkiBytes: Uint8Array): Uint8Array {
  if (spkiBytes.length !== 44) {
    throw new Error(`Expected 44-byte Ed25519 SPKI key, got ${spkiBytes.length} bytes`);
  }
  for (let i = 0; i < SPKI_ED25519_PREFIX.length; i += 1) {
    if (spkiBytes[i] !== SPKI_ED25519_PREFIX[i]) {
      throw new Error("Invalid Ed25519 SPKI DER header");
    }
  }
  return spkiBytes.slice(SPKI_ED25519_PREFIX.length);
}
