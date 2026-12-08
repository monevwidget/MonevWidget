import type { Env, TierDefinition } from "../types.js";

export const DEFAULT_MAYAR_API_BASE = "https://api.mayar.id/hl/v1";
export const DEFAULT_MAYAR_CREATE_PATH = "/invoice/create";
export const DEFAULT_REDIRECT_URL = "https://monev.maganghub.kemnaker.go.id";
export const DEFAULT_CUSTOMER_EMAIL = "supporter@monevwidget.id";
export const DEFAULT_CUSTOMER_MOBILE = "08000000000";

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

function joinUrl(base: string, path: string): string {
  const cleanBase = base.trim().replace(/\/+$/, "");
  const cleanPath = path.trim().startsWith("/") ? path.trim() : `/${path.trim()}`;
  return `${cleanBase}${cleanPath}`;
}

function asNonEmptyString(value: unknown): string | null {
  return typeof value === "string" && value.trim().length > 0 ? value.trim() : null;
}

function normalizeMayarExpiry(rawExpiredAt: unknown, fallbackIso: string): string {
  if (typeof rawExpiredAt === "number" && Number.isFinite(rawExpiredAt)) {
    const ms = rawExpiredAt > 1e12 ? rawExpiredAt : rawExpiredAt * 1000;
    return new Date(ms).toISOString();
  }
  if (typeof rawExpiredAt === "string" && rawExpiredAt.trim().length > 0) {
    const parsed = Date.parse(rawExpiredAt);
    if (!Number.isNaN(parsed)) {
      return new Date(parsed).toISOString();
    }
  }
  return fallbackIso;
}

function buildMayarPayload(
  createPath: string,
  input: CreateMayarPaymentInput,
  env: Env,
): Record<string, unknown> {
  const normalizedPath = createPath.toLowerCase();
  const shortHash = input.userHash.slice(0, 8);
  const customerName = `MonevWidget Supporter ${shortHash}`;
  const customerEmail = env.MAYAR_CUSTOMER_EMAIL?.trim() || DEFAULT_CUSTOMER_EMAIL;
  const customerMobile = env.MAYAR_CUSTOMER_MOBILE?.trim() || DEFAULT_CUSTOMER_MOBILE;
  const redirectUrl = env.MAYAR_REDIRECT_URL?.trim() || DEFAULT_REDIRECT_URL;

  if (normalizedPath.includes("qrcode")) {
    return {
      amount: input.tier.amountIdr,
    };
  }

  if (normalizedPath.includes("payment")) {
    return {
      name: customerName,
      email: customerEmail,
      amount: input.tier.amountIdr,
      mobile: customerMobile,
      redirectURL: redirectUrl,
      description: `${input.tier.description} [tx:${input.transactionId}]`,
      expiredAt: input.expiresAtIso,
    };
  }

  // Default: Mayar Headless `/invoice/create` supports `items` + `extraData` for deterministic webhook matching.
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
    extraData: {
      transaction_id: input.transactionId,
      user_hash: input.userHash,
      tier: input.tier.id,
    },
  };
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
  let parsed: Record<string, unknown> | null = null;
  if (rawText) {
    try {
      parsed = JSON.parse(rawText) as Record<string, unknown>;
    } catch {
      parsed = null;
    }
  }

  if (!response.ok) {
    const upstreamMsg =
      asNonEmptyString(parsed?.messages) ??
      asNonEmptyString(parsed?.message) ??
      `Mayar API returned HTTP ${response.status}`;
    throw new MayarApiError(upstreamMsg, 502);
  }

  const data =
    parsed && typeof parsed.data === "object" && parsed.data !== null
      ? (parsed.data as Record<string, unknown>)
      : parsed ?? {};

  const mayarId = asNonEmptyString(data.id) ?? asNonEmptyString(data.invoiceId);
  const mayarTransactionId =
    asNonEmptyString(data.transactionId) ?? asNonEmptyString(data.transaction_id);
  const paymentUrl =
    asNonEmptyString(data.link) ??
    asNonEmptyString(data.paymentUrl) ??
    asNonEmptyString(data.payment_url) ??
    asNonEmptyString(data.checkoutUrl);
  const qrisPayload =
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
    (createPath.toLowerCase().includes("qrcode") ? asNonEmptyString(data.url) : null);

  if (!paymentUrl && !qrisPayload && !qrisImageUrl) {
    throw new MayarApiError("Mayar API response did not include a payment link or QRIS payload", 502);
  }

  return {
    mayarId,
    mayarTransactionId,
    qrisPayload,
    qrisImageUrl,
    paymentUrl,
    expiresAt: normalizeMayarExpiry(data.expiredAt, input.expiresAtIso),
  };
}
