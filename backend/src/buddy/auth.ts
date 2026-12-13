import { bytesToBase64Url, bytesToHex } from "../crypto/ed25519.js";
import { jsonError } from "../http.js";
import type { BuddyStore } from "./store.js";
import type { BuddyIdentity } from "./types.js";

/** 32 symbols without I, O, 0, 1: 8 characters carry 40 bits and a byte maps onto it without bias. */
export const HANDLE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
export const HANDLE_LENGTH = 8;
const HANDLE_REGEX = /^[A-HJ-NP-Z2-9]{8}$/;
const SECRET_REGEX = /^[A-Za-z0-9_-]{43}$/;

export type RandomBytes = (length: number) => Uint8Array;

export const defaultRandomBytes: RandomBytes = (length) => crypto.getRandomValues(new Uint8Array(length));

export function generateHandle(random: RandomBytes = defaultRandomBytes): string {
  const bytes = random(HANDLE_LENGTH);
  let out = "";
  for (let i = 0; i < HANDLE_LENGTH; i += 1) {
    out += HANDLE_ALPHABET[bytes[i]! & 31];
  }
  return out;
}

export function generateSecret(random: RandomBytes = defaultRandomBytes): string {
  return bytesToBase64Url(random(32));
}

/** Accepts `MN-ABCD-EFGH`, `GR-ABCD-EFGH`, `abcd efgh`, or `ABCDEFGH` and returns the canonical 8 chars. */
function normalizeCodeWithPrefix(input: unknown, prefix: "MN" | "GR"): string | null {
  if (typeof input !== "string") {
    return null;
  }
  let cleaned = input.toUpperCase().replace(/[\s-]+/g, "");
  if (cleaned.startsWith(prefix) && cleaned.length === HANDLE_LENGTH + 2) {
    cleaned = cleaned.slice(2);
  }
  return HANDLE_REGEX.test(cleaned) ? cleaned : null;
}

/** Accepts `MN-ABCD-EFGH`, `abcd efgh` or `ABCDEFGH` and returns the canonical 8 characters, or null. */
export function normalizeHandle(input: unknown): string | null {
  return normalizeCodeWithPrefix(input, "MN");
}

/** Accepts `GR-ABCD-EFGH`, `abcd efgh` or `ABCDEFGH` and returns the canonical 8 characters, or null. */
export function normalizeGroupCode(input: unknown): string | null {
  return normalizeCodeWithPrefix(input, "GR");
}

export async function hashSecret(secret: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(secret));
  return bytesToHex(new Uint8Array(digest));
}

/** Compares equal-length hex digests without an early exit. */
export function timingSafeEqualHex(a: string, b: string): boolean {
  if (a.length !== b.length) {
    return false;
  }
  let diff = 0;
  for (let i = 0; i < a.length; i += 1) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

export type BuddyAuthResult =
  | { ok: true; identity: BuddyIdentity }
  | { ok: false; response: Response };

/** `Authorization: Buddy <handle>.<secret>`; only the SHA-256 of the secret is stored. */
export async function authenticateBuddy(request: Request, store: BuddyStore): Promise<BuddyAuthResult> {
  const unauthorized = (): BuddyAuthResult => ({
    ok: false,
    response: jsonError(401, "unauthorized", "Missing or invalid buddy credentials"),
  });

  const header = request.headers.get("Authorization") ?? "";
  const match = /^Buddy ([A-HJ-NP-Z2-9]{8})\.([A-Za-z0-9_-]{43})$/.exec(header.trim());
  if (!match || !HANDLE_REGEX.test(match[1]!) || !SECRET_REGEX.test(match[2]!)) {
    return unauthorized();
  }

  const identity = await store.getIdentity(match[1]!);
  if (!identity) {
    return unauthorized();
  }
  const presented = await hashSecret(match[2]!);
  if (!timingSafeEqualHex(presented, identity.secret_hash)) {
    return unauthorized();
  }
  return { ok: true, identity };
}
