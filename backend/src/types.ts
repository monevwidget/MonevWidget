export type DonationTier = "esteh_5k" | "kopi_10k" | "paket_25k";

export type TransactionStatus = "PENDING" | "PAID" | "EXPIRED" | "FAILED";

export interface TierDefinition {
  id: DonationTier;
  amountIdr: number;
  label: string;
  description: string;
  unlockedThemes: readonly string[];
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
}

export interface LicensePayload {
  user_hash: string;
  tier: DonationTier;
  unlocked_themes: string[];
  issued_at: string;
}

export interface Env {
  DONATIONS_KV?: KVNamespace;
  MAYAR_API_BASE?: string;
  MAYAR_CREATE_PATH?: string;
  MAYAR_API_KEY?: string;
  MAYAR_WEBHOOK_TOKEN?: string;
  MAYAR_WEBHOOK_SECRET?: string;
  ED25519_PRIVATE_KEY?: string;
  MAYAR_REDIRECT_URL?: string;
  MAYAR_CUSTOMER_EMAIL?: string;
  MAYAR_CUSTOMER_MOBILE?: string;
  PAYMENT_TTL_SECONDS?: string;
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
  fetchImpl?: typeof fetch;
  now?: () => number;
  uuid?: () => string;
}
