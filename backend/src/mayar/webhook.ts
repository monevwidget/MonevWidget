import { bytesToBase64, bytesToHex } from "../crypto/ed25519.js";
import type { Env } from "../types.js";

const textEncoder = new TextEncoder();

export interface WebhookAuthResult {
  ok: boolean;
  status: number;
  error?: string;
}

export interface ParsedMayarWebhook {
  event: string;
  ignored: boolean;
  isPaid: boolean;
  directTransactionId: string | null;
  mayarRefs: string[];
  amount: number | null;
}

function toArrayBuffer(bytes: Uint8Array): ArrayBuffer {
  return bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength) as ArrayBuffer;
}

async function constantTimeEqual(a: string, b: string): Promise<boolean> {
  const [hashA, hashB] = await Promise.all([
    crypto.subtle.digest("SHA-256", toArrayBuffer(textEncoder.encode(a))),
    crypto.subtle.digest("SHA-256", toArrayBuffer(textEncoder.encode(b))),
  ]);
  const bytesA = new Uint8Array(hashA);
  const bytesB = new Uint8Array(hashB);
  let diff = 0;
  for (let i = 0; i < bytesA.length; i += 1) {
    diff |= bytesA[i]! ^ bytesB[i]!;
  }
  return diff === 0;
}

function extractBearerToken(authHeader: string | null): string | null {
  if (!authHeader) {
    return null;
  }
  const match = /^Bearer\s+(.+)$/i.exec(authHeader.trim());
  return match?.[1]?.trim() || null;
}

function normalizeSignatureCandidate(rawHeader: string): string {
  const trimmed = rawHeader.trim();
  if (trimmed.toLowerCase().startsWith("sha256=")) {
    return trimmed.slice("sha256=".length).trim();
  }
  return trimmed;
}

async function verifyHmacSignature(
  rawBody: string,
  secret: string,
  signatureHeader: string,
): Promise<boolean> {
  const key = await crypto.subtle.importKey(
    "raw",
    toArrayBuffer(textEncoder.encode(secret)),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const macBuffer = await crypto.subtle.sign(
    "HMAC",
    key,
    toArrayBuffer(textEncoder.encode(rawBody)),
  );
  const macBytes = new Uint8Array(macBuffer);
  const expectedHex = bytesToHex(macBytes);
  const expectedBase64 = bytesToBase64(macBytes);

  const candidate = normalizeSignatureCandidate(signatureHeader);
  const [hexMatch, base64Match] = await Promise.all([
    constantTimeEqual(candidate.toLowerCase(), expectedHex),
    constantTimeEqual(candidate, expectedBase64),
  ]);
  return hexMatch || base64Match;
}

export async function verifyMayarWebhookRequest(
  request: Request,
  rawBody: string,
  env: Env,
): Promise<WebhookAuthResult> {
  const expectedToken = env.MAYAR_WEBHOOK_TOKEN?.trim() || "";
  const hmacSecret = env.MAYAR_WEBHOOK_SECRET?.trim() || "";

  if (!expectedToken && !hmacSecret) {
    return {
      ok: false,
      status: 500,
      error: "Webhook verification is not configured on the server",
    };
  }

  if (expectedToken) {
    const url = new URL(request.url);
    const candidates = [
      request.headers.get("x-mayar-token"),
      request.headers.get("x-callback-token"),
      request.headers.get("x-webhook-token"),
      extractBearerToken(request.headers.get("authorization")),
      url.searchParams.get("token"),
    ].filter((val): val is string => typeof val === "string" && val.trim().length > 0);

    let tokenMatched = false;
    for (const candidate of candidates) {
      if (await constantTimeEqual(candidate.trim(), expectedToken)) {
        tokenMatched = true;
        break;
      }
    }
    if (!tokenMatched) {
      return { ok: false, status: 401, error: "Invalid webhook token" };
    }
  }

  if (hmacSecret) {
    const signatureHeader =
      request.headers.get("x-mayar-signature") ??
      request.headers.get("x-webhook-signature") ??
      request.headers.get("x-signature");

    if (!signatureHeader || !signatureHeader.trim()) {
      return { ok: false, status: 401, error: "Missing webhook signature header" };
    }

    const validHmac = await verifyHmacSignature(rawBody, hmacSecret, signatureHeader);
    if (!validHmac) {
      return { ok: false, status: 401, error: "Invalid webhook signature" };
    }
  }

  return { ok: true, status: 200 };
}

function asNonEmptyString(value: unknown): string | null {
  return typeof value === "string" && value.trim().length > 0 ? value.trim() : null;
}

function isPaidStatus(rawStatus: unknown): boolean {
  if (rawStatus === true) {
    return true;
  }
  if (typeof rawStatus === "string") {
    const normalized = rawStatus.trim().toLowerCase();
    return (
      normalized === "paid" ||
      normalized === "settled" ||
      normalized === "success" ||
      normalized === "completed"
    );
  }
  return false;
}

function extractTxTagFromDescription(description: string | null): string | null {
  if (!description) {
    return null;
  }
  const match = /\[tx:([a-zA-Z0-9_-]{8,128})\]/.exec(description);
  return match?.[1] ?? null;
}

function parseWebhookAmount(rawAmount: unknown): number | null {
  if (typeof rawAmount === "number") {
    return Number.isFinite(rawAmount) && rawAmount >= 0 ? rawAmount : null;
  }
  if (typeof rawAmount === "string") {
    const trimmed = rawAmount.trim();
    if (!/^\d+(\.\d+)?$/.test(trimmed)) {
      return null;
    }
    const parsed = Number(trimmed);
    return Number.isFinite(parsed) && parsed >= 0 ? parsed : null;
  }
  return null;
}

const PAID_EVENT_NAMES = new Set(["payment.received", "payment.completed", "invoice.paid"]);

export function parseMayarWebhookPayload(rawBody: string): ParsedMayarWebhook {
  let root: Record<string, unknown>;
  try {
    const parsed = JSON.parse(rawBody);
    if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
      throw new Error("Webhook body must be a JSON object");
    }
    root = parsed as Record<string, unknown>;
  } catch {
    throw new Error("Invalid JSON webhook payload");
  }

  const event = asNonEmptyString(root.event)?.toLowerCase() ?? "";
  const data =
    typeof root.data === "object" && root.data !== null && !Array.isArray(root.data)
      ? (root.data as Record<string, unknown>)
      : root;

  const ignored = event.length > 0 && !PAID_EVENT_NAMES.has(event);
  const extraData =
    typeof data.extraData === "object" && data.extraData !== null && !Array.isArray(data.extraData)
      ? (data.extraData as Record<string, unknown>)
      : null;

  const directTransactionId =
    asNonEmptyString(extraData?.transaction_id) ??
    asNonEmptyString(extraData?.transactionId) ??
    asNonEmptyString(data.externalId) ??
    extractTxTagFromDescription(
      asNonEmptyString(data.description) ?? asNonEmptyString(data.productDescription),
    );

  const mayarRefs = [
    asNonEmptyString(data.transactionId),
    asNonEmptyString(data.transaction_id),
    asNonEmptyString(data.id),
    asNonEmptyString(data.invoiceId),
  ].filter((ref): ref is string => ref !== null);

  const amount = parseWebhookAmount(data.amount);

  return {
    event: event || "unknown",
    ignored,
    isPaid:
      !ignored &&
      (isPaidStatus(data.status) || (event === "payment.received" && data.status === undefined)),
    directTransactionId,
    mayarRefs,
    amount,
  };
}
