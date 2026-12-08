#!/usr/bin/env node
/**
 * Generates an Ed25519 keypair for MonevWidget license signing and verification.
 *
 * Outputs:
 * 1. PKCS#8 DER base64 private key -> configure as Cloudflare Worker secret `ED25519_PRIVATE_KEY`
 * 2. SPKI X.509 DER (44 bytes) base64 public key -> for JCA API 33+ / BouncyCastle
 * 3. Raw 32-byte Ed25519 public key (base64 & hex) -> for Google Tink / Lazysodium / pure-Kotlin verifier
 */

const { subtle } = globalThis.crypto;

if (!subtle) {
  console.error("Web Crypto API (globalThis.crypto.subtle) is required (Node 20+).");
  process.exit(1);
}

const SPKI_HEADER_HEX = "302a300506032b6570032100";

const keyPair = await subtle.generateKey({ name: "Ed25519" }, true, ["sign", "verify"]);

const pkcs8Bytes = Buffer.from(await subtle.exportKey("pkcs8", keyPair.privateKey));
const spkiBytes = Buffer.from(await subtle.exportKey("spki", keyPair.publicKey));
const rawPublicBytes = Buffer.from(await subtle.exportKey("raw", keyPair.publicKey));

const spkiPrefixHex = spkiBytes.subarray(0, 12).toString("hex");
if (spkiPrefixHex !== SPKI_HEADER_HEX || rawPublicBytes.length !== 32) {
  throw new Error("Unexpected Ed25519 key encoding output from Web Crypto");
}

console.log("=== MonevWidget Ed25519 Keypair ===");
console.log("");
console.log("[1] Cloudflare Worker Secret (ED25519_PRIVATE_KEY — KEEP SECRET, NEVER COMMIT):");
console.log(`PKCS8_BASE64=${pkcs8Bytes.toString("base64")}`);
console.log("");
console.log("[2] Android Verification Public Key (safe to embed in APK):");
console.log(`SPKI_DER_BASE64=${spkiBytes.toString("base64")}`);
console.log(`RAW_32B_BASE64=${rawPublicBytes.toString("base64")}`);
console.log(`RAW_32B_BASE64URL=${rawPublicBytes.toString("base64url")}`);
console.log(`RAW_32B_HEX=${rawPublicBytes.toString("hex")}`);
console.log("");
console.log("Set Worker secret with:");
console.log("  npx wrangler secret put ED25519_PRIVATE_KEY");
