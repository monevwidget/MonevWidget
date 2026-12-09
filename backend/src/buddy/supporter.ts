import { verifyLicenseToken } from "../crypto/ed25519.js";
import type { Env } from "../types.js";

/**
 * A device counts as supporter when its license token verifies against `ED25519_PUBLIC_KEY`.
 * The public key is not secret and lives in `[vars]`. When it is missing the answer is always false,
 * so a misconfigured Worker falls back to the free friend cap instead of granting it to everyone.
 */
export async function isSupporterLicense(env: Env, token: unknown): Promise<boolean> {
  if (typeof token !== "string" || token.trim() === "") {
    return false;
  }
  const publicKey = env.ED25519_PUBLIC_KEY?.trim();
  if (!publicKey) {
    return false;
  }
  try {
    return (await verifyLicenseToken(token.trim(), publicKey)) !== null;
  } catch {
    return false;
  }
}
