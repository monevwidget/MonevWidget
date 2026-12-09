/**
 * Shared strict amount parser for Mayar payloads (webhooks, transaction detail,
 * payment request detail). Accepts non-negative finite numbers or plain decimal
 * strings ("5000", "5000.00"). Rejects exponent / hex / signed / empty input.
 */
export function parseMayarAmount(rawAmount: unknown): number | null {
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
