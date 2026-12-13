export type DonationTier = "esteh_5k" | "kopi_10k" | "paket_25k";

export type TransactionStatus = "PENDING" | "PAID" | "EXPIRED" | "FAILED";

export interface TierDefinition {
  id: DonationTier;
  amountIdr: number;
  label: string;
  description: string;
  unlockedThemes: readonly string[];
  /** Retired from the app (single Rp10.000 bundle) but still accepted for older clients and old licenses. */
  legacy?: boolean;
}

export interface TransactionRecord {
  transaction_id: string;
  user_hash: string;
  tier: DonationTier;
  amount: number;
  currency: "IDR";
  status: TransactionStatus;
  mayar_id: string | null;
  mayar_transaction_id: string | null;
  qris_payload: string | null;
  qris_image_url: string | null;
  payment_url: string | null;
  created_at: string;
  expires_at: string;
  paid_at: string | null;
  unlocked_themes: string[] | null;
  license_token: string | null;
  /**
   * Device the license is bound to: base64url P-256 point. Records paid through an app older than
   * 0.1.3 have none and keep a v1 license, which is tied to nothing and never expires.
   */
  device_key?: string | null;
  /** ISO time the license was withdrawn (refund, abuse). A revoked record never issues or renews one. */
  revoked_at?: string | null;
  /** Times the license was moved to another device through /api/license/restore. */
  rebind_count?: number;
}

/** License for apps older than 0.1.3: a signed statement about a participant, nothing more. */
export interface LicensePayloadV1 {
  user_hash: string;
  tier: DonationTier;
  unlocked_themes: string[];
  issued_at: string;
}

/** License from 0.1.3 on: also names the transaction it was issued from, the device allowed to use it, and when it lapses offline. */
export interface LicensePayloadV2 extends LicensePayloadV1 {
  v: 2;
  tx: string;
  device_key: string;
  expires_at: string;
}

export type LicensePayload = LicensePayloadV1 | LicensePayloadV2;

/** Minimal shape of a Workers Rate Limiting binding: `env.<NAME>.limit({ key })` decides, the Worker obeys. */
export interface RateLimiter {
  limit(options: { key: string }): Promise<{ success: boolean }>;
}

export interface Env {
  DONATIONS_KV?: KVNamespace;
  BUDDY_DB?: D1Database;
  /** Per-caller brake, shared by every route through the prefix of the limiter key. Absent in local dev: nothing is limited. */
  IP_RATE_LIMITER?: RateLimiter;
  /** Account-wide brake for the routes that write to KV or call Mayar. */
  GLOBAL_RATE_LIMITER?: RateLimiter;
  MAYAR_API_BASE?: string;
  MAYAR_CREATE_PATH?: string;
  MAYAR_API_KEY?: string;
  MAYAR_WEBHOOK_TOKEN?: string;
  MAYAR_WEBHOOK_SECRET?: string;
  ED25519_PRIVATE_KEY?: string;
  /** Public half of the license key (not secret). Lets the Worker recognise supporters for the friend cap. */
  ED25519_PUBLIC_KEY?: string;
  /** Offline life of a v2 license in seconds. Default 30 days, allowed 1 hour to 90 days. */
  LICENSE_TOKEN_TTL_SECONDS?: string;
  /** Times a license may move to another device through /api/license/restore. Default 5. */
  LICENSE_MAX_REBINDS?: string;
  MAYAR_REDIRECT_URL?: string;
  MAYAR_CUSTOMER_EMAIL?: string;
  MAYAR_CUSTOMER_MOBILE?: string;
  PAYMENT_TTL_SECONDS?: string;
  /** New invoices per UTC day before `429 daily_quota_exceeded`. Default 150. */
  MAX_DAILY_DONATION_CREATES?: string;
  ALLOWED_ORIGIN?: string;
}

export interface KVPutOptions {
  expirationTtl?: number;
}

export interface KVStore {
  get(key: string): Promise<string | null>;
  put(key: string, value: string, options?: KVPutOptions): Promise<void>;
  delete(key: string): Promise<void>;
}

export interface RuntimeDeps {
  kv?: KVStore;
  buddyDb?: D1Database;
  fetchImpl?: typeof fetch;
  now?: () => number;
  uuid?: () => string;
  randomBytes?: (length: number) => Uint8Array;
  ipRateLimiter?: RateLimiter;
  globalRateLimiter?: RateLimiter;
}
