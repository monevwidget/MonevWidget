import type { Env, TierDefinition, TransactionRecord } from "../types.js";
import { parseMayarAmount } from "./amount.js";

export const DEFAULT_MAYAR_API_BASE = "https://api.mayar.id/hl/v2";
export const DEFAULT_MAYAR_CREATE_PATH = "/payments/create";
export const DEFAULT_REDIRECT_URL = "https://monev.maganghub.kemnaker.go.id";
export const DEFAULT_CUSTOMER_EMAIL = "supporter@monevwidget.id";
export const DEFAULT_CUSTOMER_MOBILE = "08000000000";
/** Server-owned native channel. Must be enabled in the Mayar payment channel settings. */
export const NATIVE_PAYMENT_METHOD = "qris";

export interface CreateMayarPaymentInput {
  transactionId: string;
  userHash: string;
  tier: TierDefinition;
  expiresAtIso: string;
}

export interface MayarPaymentResult {
  mayarId: string | null;
  mayarTransactionId: string | null;
  qrisPayload: string | null;
  qrisImageUrl: string | null;
  paymentUrl: string | null;
  expiresAt: string;
}

export class MayarApiError extends Error {
  constructor(
    message: string,
    public readonly statusCode: number,
  ) {
    super(message);
    this.name = "MayarApiError";
  }
}

type JsonObject = Record<string, unknown>;

function joinUrl(base: string, path: string): string {
  const cleanBase = base.trim().replace(/\/+$/, "");
  const cleanPath = path.trim().startsWith("/") ? path.trim() : `/${path.trim()}`;
  return `${cleanBase}${cleanPath}`;
}

function asNonEmptyString(value: unknown): string | null {
  return typeof value === "string" && value.trim().length > 0 ? value.trim() : null;
}

function asObject(value: unknown): JsonObject | null {
  return typeof value === "object" && value !== null && !Array.isArray(value)
    ? (value as JsonObject)
    : null;
}

/** Parses epoch seconds / epoch millis / ISO 8601 strings into epoch millis, or null. */
function parseMayarTimestampMs(raw: unknown): number | null {
  if (typeof raw === "number" && Number.isFinite(raw) && raw > 0) {
    return raw > 1e12 ? raw : raw * 1000;
  }
  if (typeof raw === "string" && raw.trim().length > 0) {
    const trimmed = raw.trim();
    if (/^\d+$/.test(trimmed)) {
      return parseMayarTimestampMs(Number(trimmed));
    }
    const parsed = Date.parse(trimmed);
    return Number.isNaN(parsed) ? null : parsed;
  }
  return null;
}

function bodyStatusIsError(parsed: JsonObject | null): boolean {
  // Mayar V2: the body `statusCode` is authoritative (some endpoints return HTTP 200 with an error code).
  const code = parsed?.statusCode;
  return typeof code === "number" && (code < 200 || code >= 300);
}

function upstreamMessage(parsed: JsonObject | null, fallback: string): string {
  return asNonEmptyString(parsed?.messages) ?? asNonEmptyString(parsed?.message) ?? fallback;
}

function isQrCodePath(normalizedPath: string): boolean {
  return normalizedPath.includes("qrcode") || normalizedPath.includes("qr-code");
}

/** V2 single payment request (`/payments/create`), as opposed to legacy V1 `/payment/create`. */
function isV2PaymentsPath(normalizedPath: string): boolean {
  return /\/payments\/create\/?$/.test(normalizedPath);
}

function buildMayarPayload(
  createPath: string,
  input: CreateMayarPaymentInput,
  env: Env,
): JsonObject {
  const normalizedPath = createPath.trim().toLowerCase();
  const shortHash = input.userHash.slice(0, 8);
  const customerName = `MonevWidget Supporter ${shortHash}`;
  const customerEmail = env.MAYAR_CUSTOMER_EMAIL?.trim() || DEFAULT_CUSTOMER_EMAIL;
  const customerMobile = env.MAYAR_CUSTOMER_MOBILE?.trim() || DEFAULT_CUSTOMER_MOBILE;
  const redirectUrl = env.MAYAR_REDIRECT_URL?.trim() || DEFAULT_REDIRECT_URL;
  const extraData = {
    transaction_id: input.transactionId,
    user_hash: input.userHash,
    tier: input.tier.id,
  };

  if (isQrCodePath(normalizedPath)) {
    return {
      amount: input.tier.amountIdr,
    };
  }

  if (normalizedPath.includes("invoice")) {
    const isV2Invoice = normalizedPath.includes("invoices");
    return {
      name: customerName,
      email: customerEmail,
      mobile: customerMobile,
      redirectUrl,
      description: input.tier.description,
      expiredAt: input.expiresAtIso,
      items: [
        {
          quantity: 1,
          rate: input.tier.amountIdr,
          description: input.tier.description,
        },
      ],
      ...(isV2Invoice ? { paymentMethod: NATIVE_PAYMENT_METHOD } : {}),
      extraData,
    };
  }

  if (normalizedPath.includes("payment")) {
    const payload: JsonObject = {
      name: customerName,
      email: customerEmail,
      amount: input.tier.amountIdr,
      mobile: customerMobile,
      description: `${input.tier.description} [tx:${input.transactionId}]`,
      expiredAt: input.expiresAtIso,
      paymentMethod: NATIVE_PAYMENT_METHOD,
      extraData,
    };
    // Mayar V2 `/payments/create` rejects `redirectUrl` with HTTP 400 when it cannot persist it,
    // so it is omitted there. Legacy V1 `/payment/create` keeps `redirectURL`.
    if (!isV2PaymentsPath(normalizedPath)) {
      payload.redirectURL = redirectUrl;
    }
    return payload;
  }

  // Fallback for unknown custom paths: invoice-style payload with deterministic extraData.
  return {
    name: customerName,
    email: customerEmail,
    mobile: customerMobile,
    redirectUrl,
    description: input.tier.description,
    expiredAt: input.expiresAtIso,
    items: [
      {
        quantity: 1,
        rate: input.tier.amountIdr,
        description: input.tier.description,
      },
    ],
    extraData,
  };
}

export interface NativeQrisInstrument {
  qrString: string;
  expiresAtMs: number | null;
}

/**
 * Fail-closed parser for the undocumented native `paymentDetail` object returned by
 * Mayar V2 create endpoints when `paymentMethod` is pinned. Never throws; returns
 * `null` for any unknown shape so the caller falls back to the hosted `link`.
 */
export function parseNativeQrisInstrument(data: unknown): NativeQrisInstrument | null {
  try {
    const root = asObject(data);
    const paymentDetail = asObject(root?.paymentDetail);
    const qrCode = asObject(paymentDetail?.qr_code);
    const channelProperties = asObject(qrCode?.channel_properties);
    const qrString = asNonEmptyString(channelProperties?.qr_string);
    if (!qrString || qrString.length > 2048) {
      return null;
    }
    return {
      qrString,
      expiresAtMs: parseMayarTimestampMs(channelProperties?.expires_at),
    };
  } catch {
    return null;
  }
}

function resolveExpiryIso(
  candidatesMs: Array<number | null>,
  fallbackIso: string,
): string {
  const valid = candidatesMs.filter((ms): ms is number => ms !== null && Number.isFinite(ms));
  if (valid.length === 0) {
    return fallbackIso;
  }
  try {
    return new Date(Math.min(...valid)).toISOString();
  } catch {
    return fallbackIso;
  }
}

export async function createMayarPayment(
  input: CreateMayarPaymentInput,
  env: Env,
  fetchImpl: typeof fetch = fetch,
): Promise<MayarPaymentResult> {
  const apiKey = env.MAYAR_API_KEY?.trim();
  if (!apiKey) {
    throw new MayarApiError("MAYAR_API_KEY secret is not configured", 500);
  }

  const apiBase = env.MAYAR_API_BASE?.trim() || DEFAULT_MAYAR_API_BASE;
  const createPath = env.MAYAR_CREATE_PATH?.trim() || DEFAULT_MAYAR_CREATE_PATH;
  const normalizedPath = createPath.toLowerCase();
  const endpoint = joinUrl(apiBase, createPath);
  const requestBody = buildMayarPayload(createPath, input, env);

  let response: Response;
  try {
    response = await fetchImpl(endpoint, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${apiKey}`,
        "Content-Type": "application/json",
        Accept: "application/json",
      },
      body: JSON.stringify(requestBody),
    });
  } catch (err) {
    const message = err instanceof Error ? err.message : "Network error";
    throw new MayarApiError(`Failed to reach Mayar API: ${message}`, 502);
  }

  const rawText = await response.text();
  let parsed: JsonObject | null = null;
  if (rawText) {
    try {
      parsed = asObject(JSON.parse(rawText));
    } catch {
      parsed = null;
    }
  }

  if (!response.ok || bodyStatusIsError(parsed)) {
    const status = typeof parsed?.statusCode === "number" ? parsed.statusCode : response.status;
    throw new MayarApiError(
      upstreamMessage(parsed, `Mayar API returned HTTP ${status}`),
      status === 429 ? 429 : 502,
    );
  }

  const data = asObject(parsed?.data) ?? parsed ?? {};

  const mayarId = asNonEmptyString(data.id) ?? asNonEmptyString(data.invoiceId);
  const mayarTransactionId =
    asNonEmptyString(data.transactionId) ?? asNonEmptyString(data.transaction_id);
  const paymentUrl =
    asNonEmptyString(data.link) ??
    asNonEmptyString(data.paymentUrl) ??
    asNonEmptyString(data.payment_url) ??
    asNonEmptyString(data.checkoutUrl);

  const nativeQris = parseNativeQrisInstrument(data);
  const qrisPayload =
    nativeQris?.qrString ??
    asNonEmptyString(data.qris_payload) ??
    asNonEmptyString(data.qrisPayload) ??
    asNonEmptyString(data.qrString) ??
    asNonEmptyString(data.qr_string) ??
    asNonEmptyString(data.qris);
  const qrisImageUrl =
    asNonEmptyString(data.qris_image_url) ??
    asNonEmptyString(data.qrisImageUrl) ??
    asNonEmptyString(data.qrUrl) ??
    asNonEmptyString(data.qr_url) ??
    (isQrCodePath(normalizedPath) ? asNonEmptyString(data.url) : null);

  if (!paymentUrl && !qrisPayload && !qrisImageUrl) {
    throw new MayarApiError("Mayar API response did not include a payment link or QRIS payload", 502);
  }

  return {
    mayarId,
    mayarTransactionId,
    qrisPayload,
    qrisImageUrl,
    paymentUrl,
    // Channel expiry wins when earlier than the invoice/payment expiry.
    expiresAt: resolveExpiryIso(
      [nativeQris?.expiresAtMs ?? null, parseMayarTimestampMs(data.expiredAt)],
      input.expiresAtIso,
    ),
  };
}

// ---------------------------------------------------------------------------
// Active status verification (GET /transactions/{id} or GET /payments/{id})
// ---------------------------------------------------------------------------

export type MayarPaymentState = "paid" | "pending" | "expired" | "unavailable";

export type MayarStatusReason =
  | "not_configured"
  | "missing_reference"
  | "network_error"
  | "http_error"
  | "invalid_response"
  | "unknown_status"
  | "amount_mismatch"
  | "transaction_mismatch";

export interface MayarPaymentStatusResult {
  state: MayarPaymentState;
  amount: number | null;
  reason?: MayarStatusReason;
}

const PAID_STATUSES = new Set(["paid", "settled"]);
const PENDING_STATUSES = new Set(["created", "unpaid", "pending"]);
const EXPIRED_STATUSES = new Set(["closed", "expired"]);

/** Status reads always use Headless API V2, even if MAYAR_API_BASE still points to /hl/v1. */
export function resolveMayarV2Base(env: Env): string {
  const base = (env.MAYAR_API_BASE?.trim() || DEFAULT_MAYAR_API_BASE).replace(/\/+$/, "");
  return base.replace(/\/hl\/v1$/i, "/hl/v2");
}

/**
 * Reads the official payment status from Mayar. Never throws: transient network,
 * 5xx, malformed bodies and unknown shapes all resolve to `unavailable`.
 * Only `paid`/`settled` with `amount >= record.amount` (and a matching
 * `extraData.transaction_id` when present) resolves to `paid`.
 */
export async function checkMayarPaymentStatus(
  record: Pick<TransactionRecord, "transaction_id" | "amount" | "mayar_id" | "mayar_transaction_id">,
  env: Env,
  fetchImpl: typeof fetch = fetch,
): Promise<MayarPaymentStatusResult> {
  const unavailable = (reason: MayarStatusReason, amount: number | null = null): MayarPaymentStatusResult => ({
    state: "unavailable",
    amount,
    reason,
  });

  try {
    const apiKey = env.MAYAR_API_KEY?.trim();
    if (!apiKey) {
      return unavailable("not_configured");
    }

    const v2Base = resolveMayarV2Base(env);
    const mayarTransactionId = asNonEmptyString(record.mayar_transaction_id);
    const mayarId = asNonEmptyString(record.mayar_id);
    let endpoint: string;
    if (mayarTransactionId) {
      endpoint = `${v2Base}/transactions/${encodeURIComponent(mayarTransactionId)}`;
    } else if (mayarId) {
      endpoint = `${v2Base}/payments/${encodeURIComponent(mayarId)}`;
    } else {
      return unavailable("missing_reference");
    }

    let response: Response;
    try {
      response = await fetchImpl(endpoint, {
        method: "GET",
        headers: {
          Authorization: `Bearer ${apiKey}`,
          Accept: "application/json",
        },
      });
    } catch {
      return unavailable("network_error");
    }

    let parsed: JsonObject | null = null;
    try {
      const rawText = await response.text();
      parsed = rawText ? asObject(JSON.parse(rawText)) : null;
    } catch {
      parsed = null;
    }

    if (!response.ok || bodyStatusIsError(parsed)) {
      return unavailable("http_error");
    }

    const data = asObject(parsed?.data);
    if (!data) {
      return unavailable("invalid_response");
    }

    const amount = parseMayarAmount(data.amount);
    const status = asNonEmptyString(data.status)?.toLowerCase() ?? "";

    const extraData = asObject(data.extraData);
    const echoedTxId =
      asNonEmptyString(extraData?.transaction_id) ?? asNonEmptyString(extraData?.transactionId);
    if (echoedTxId !== null && echoedTxId !== record.transaction_id) {
      return unavailable("transaction_mismatch", amount);
    }

    if (PAID_STATUSES.has(status)) {
      if (amount === null || amount < record.amount) {
        return unavailable("amount_mismatch", amount);
      }
      return { state: "paid", amount };
    }
    if (PENDING_STATUSES.has(status)) {
      return { state: "pending", amount };
    }
    if (EXPIRED_STATUSES.has(status)) {
      return { state: "expired", amount };
    }
    return unavailable("unknown_status", amount);
  } catch {
    return unavailable("invalid_response");
  }
}
