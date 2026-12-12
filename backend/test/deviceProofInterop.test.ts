import { createHash, createECDH, createPrivateKey, sign } from "node:crypto";
import { describe, expect, it } from "vitest";
import { DEVICE_PROOF_CONTEXT, deviceProofMessage, normalizeDeviceKey, verifyDeviceProof } from "../src/crypto/deviceKey.ts";

// A fixed test vector shared with the Android app's unit tests. The app test holds the same numbers and
// proves a phone signs the bytes this verifier accepts. Regenerate both sides together, never one alone.
export const INTEROP_SCALAR_HEX = createHash("sha256").update("monevwidget interop vector").digest("hex");
export const INTEROP_TX = "interop-0000-0001";
export const INTEROP_TS = 1_798_675_200_000;

export function base64url(bytes: Buffer): string {
  return bytes.toString("base64url");
}

/** The private scalar as a 32-byte P-256 key, the way a phone holds it. */
export function interopKeyPair(): { privateKey: ReturnType<typeof createPrivateKey>; deviceKey: string } {
  const scalar = Buffer.from(INTEROP_SCALAR_HEX, "hex");
  const ecdh = createECDH("prime256v1");
  ecdh.setPrivateKey(scalar);
  const point = ecdh.getPublicKey();
  const x = point.subarray(1, 33);
  const y = point.subarray(33, 65);
  const privateKey = createPrivateKey({
    key: { kty: "EC", crv: "P-256", x: base64url(x), y: base64url(y), d: base64url(scalar) },
    format: "jwk",
  });
  return { privateKey, deviceKey: base64url(Buffer.concat([x, y])) };
}

/** The proof an app sends: `r || s` in base64url. */
export function interopProof(purpose: string, reference: string, timestampMillis: number): string {
  const { privateKey } = interopKeyPair();
  const data = Buffer.from(deviceProofMessage(purpose, reference, String(timestampMillis)), "utf8");
  return base64url(sign("sha256", data, { key: privateKey, dsaEncoding: "ieee-p1363" }));
}

describe("device proof interop vector", () => {
  it("is a point this server accepts, spelled the way it stores it", () => {
    const { deviceKey } = interopKeyPair();
    expect(deviceKey).toHaveLength(86);
    expect(normalizeDeviceKey(deviceKey)).toBe(deviceKey);
  });

  it("verifies a proof in the exact bytes an Android phone sends", async () => {
    const { deviceKey } = interopKeyPair();
    const proof = interopProof("refresh", INTEROP_TX, INTEROP_TS);
    expect(proof).toHaveLength(86);
    const message = deviceProofMessage("refresh", INTEROP_TX, String(INTEROP_TS));
    expect(message).toBe(`${DEVICE_PROOF_CONTEXT}:refresh:${INTEROP_TX}:${INTEROP_TS}`);
    await expect(verifyDeviceProof(deviceKey, message, proof)).resolves.toBe(true);
  });

  it("refuses the proof when one byte of the message differs", async () => {
    const { deviceKey } = interopKeyPair();
    const proof = interopProof("refresh", INTEROP_TX, INTEROP_TS);
    const other = deviceProofMessage("restore", INTEROP_TX, String(INTEROP_TS));
    await expect(verifyDeviceProof(deviceKey, other, proof)).resolves.toBe(false);
  });
});
