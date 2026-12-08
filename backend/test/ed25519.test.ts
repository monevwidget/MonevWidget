import { describe, expect, it } from "vitest";
import {
  PKCS8_ED25519_PREFIX,
  SPKI_ED25519_PREFIX,
  base64UrlToBytes,
  bytesToBase64,
  bytesToBase64Url,
  bytesToHex,
  extractRawPublicKeyFromSpki,
  importEd25519PrivateKey,
  signLicensePayload,
  verifyLicenseToken,
} from "../src/crypto/ed25519.js";
import type { LicensePayload } from "../src/types.js";

async function generateTestKeyMaterial() {
  const kp = (await crypto.subtle.generateKey(
    { name: "Ed25519" },
    true,
    ["sign", "verify"],
  )) as CryptoKeyPair;
  const pkcs8Bytes = new Uint8Array(
    (await crypto.subtle.exportKey("pkcs8", kp.privateKey)) as ArrayBuffer,
  );
  const spkiBytes = new Uint8Array(
    (await crypto.subtle.exportKey("spki", kp.publicKey)) as ArrayBuffer,
  );
  const rawPublicBytes = new Uint8Array(
    (await crypto.subtle.exportKey("raw", kp.publicKey)) as ArrayBuffer,
  );
  const privateJwk = (await crypto.subtle.exportKey("jwk", kp.privateKey)) as JsonWebKey;
  const publicJwk = (await crypto.subtle.exportKey("jwk", kp.publicKey)) as JsonWebKey;
  const rawSeedBytes = pkcs8Bytes.slice(PKCS8_ED25519_PREFIX.length);

  return {
    pkcs8Base64: bytesToBase64(pkcs8Bytes),
    pkcs8Pem: `-----BEGIN PRIVATE KEY-----\n${bytesToBase64(pkcs8Bytes)}\n-----END PRIVATE KEY-----`,
    rawSeedHex: bytesToHex(rawSeedBytes),
    privateJwkJson: JSON.stringify(privateJwk),
    spkiBytes,
    spkiBase64: bytesToBase64(spkiBytes),
    spkiPem: `-----BEGIN PUBLIC KEY-----\n${bytesToBase64(spkiBytes)}\n-----END PUBLIC KEY-----`,
    rawPublicBytes,
    rawPublicBase64: bytesToBase64(rawPublicBytes),
    rawPublicBase64Url: bytesToBase64Url(rawPublicBytes),
    rawPublicHex: bytesToHex(rawPublicBytes),
    publicJwkJson: JSON.stringify(publicJwk),
  };
}

describe("Ed25519 license signing & Android public key encoding", () => {
  const samplePayload: LicensePayload = {
    user_hash: "a".repeat(64),
    tier: "kopi_10k",
    unlocked_themes: ["pixel_cat", "retro_bot"],
    issued_at: "2026-12-08T13:20:00.000Z",
  };

  it("produces compact base64url payload.signature verifiable via SPKI, raw 32-byte, PEM, and JWK", async () => {
    const keys = await generateTestKeyMaterial();
    const token = await signLicensePayload(samplePayload, keys.pkcs8Base64);

    const parts = token.split(".");
    expect(parts).toHaveLength(2);
    expect(parts[0]).toMatch(/^[A-Za-z0-9_-]+$/);
    expect(parts[1]).toMatch(/^[A-Za-z0-9_-]+$/);

    const decodedJson = JSON.parse(new TextDecoder().decode(base64UrlToBytes(parts[0]!)));
    expect(decodedJson).toEqual(samplePayload);
    expect(base64UrlToBytes(parts[1]!).length).toBe(64);

    // Exact Android verification invariant: Ed25519 verifies US-ASCII bytes of payloadB64u
    const spkiCryptoKey = await crypto.subtle.importKey(
      "spki",
      keys.spkiBytes,
      { name: "Ed25519" },
      false,
      ["verify"],
    );
    const directValid = await crypto.subtle.verify(
      { name: "Ed25519" },
      spkiCryptoKey,
      base64UrlToBytes(parts[1]!),
      new TextEncoder().encode(parts[0]!),
    );
    expect(directValid).toBe(true);

    // Check SPKI prefix invariant documented for Android
    expect(keys.spkiBytes.slice(0, 12)).toEqual(SPKI_ED25519_PREFIX);
    expect(extractRawPublicKeyFromSpki(keys.spkiBytes)).toEqual(keys.rawPublicBytes);

    // Verify all supported public key formats
    for (const pubFormat of [
      keys.spkiBase64,
      keys.spkiPem,
      keys.rawPublicBase64,
      keys.rawPublicBase64Url,
      keys.rawPublicHex,
      keys.publicJwkJson,
    ]) {
      const verified = await verifyLicenseToken(token, pubFormat);
      expect(verified).toEqual(samplePayload);
    }
  });

  it("imports PKCS#8 PEM, JWK JSON, and 32-byte raw seed private keys", async () => {
    const keys = await generateTestKeyMaterial();
    for (const privFormat of [
      keys.pkcs8Base64,
      keys.pkcs8Pem,
      keys.rawSeedHex,
      keys.privateJwkJson,
    ]) {
      const imported = await importEd25519PrivateKey(privFormat);
      expect(imported.type).toBe("private");
      const token = await signLicensePayload(samplePayload, privFormat);
      const verified = await verifyLicenseToken(token, keys.rawPublicBase64);
      expect(verified).toEqual(samplePayload);
    }
  });

  it("rejects tampered payloads, wrong signatures, wrong keys, and malformed tokens", async () => {
    const keys = await generateTestKeyMaterial();
    const otherKeys = await generateTestKeyMaterial();
    const token = await signLicensePayload(samplePayload, keys.pkcs8Base64);
    const [payloadB64u, sigB64u] = token.split(".");

    // Tamper payload (escalate tier)
    const tamperedPayload: LicensePayload = {
      ...samplePayload,
      tier: "paket_25k",
      unlocked_themes: ["pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob"],
    };
    const tamperedPayloadB64u = bytesToBase64Url(
      new TextEncoder().encode(JSON.stringify(tamperedPayload)),
    );
    expect(await verifyLicenseToken(`${tamperedPayloadB64u}.${sigB64u}`, keys.spkiBase64)).toBeNull();

    // Tamper signature byte
    const sigBytes = base64UrlToBytes(sigB64u!);
    sigBytes[0] = (sigBytes[0]! ^ 0xff) & 0xff;
    const tamperedSigToken = `${payloadB64u}.${bytesToBase64Url(sigBytes)}`;
    expect(await verifyLicenseToken(tamperedSigToken, keys.spkiBase64)).toBeNull();

    // Wrong public key
    expect(await verifyLicenseToken(token, otherKeys.spkiBase64)).toBeNull();

    // Malformed tokens
    expect(await verifyLicenseToken("not-a-token", keys.spkiBase64)).toBeNull();
    expect(await verifyLicenseToken(`${payloadB64u}.${sigB64u}.extra`, keys.spkiBase64)).toBeNull();
    expect(await verifyLicenseToken(`${payloadB64u}.short`, keys.spkiBase64)).toBeNull();
  });
});
