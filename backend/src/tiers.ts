import type { DonationTier, TierDefinition } from "./types.js";

/** Every paid theme. `kopi_10k` is the single supporter bundle and grants all of them. */
const ALL_PAID_THEMES = ["pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob"] as const;

export const DONATION_TIERS: Readonly<Record<DonationTier, TierDefinition>> = {
  // Legacy tier: kept creatable so app versions before the single bundle still work.
  // The current app treats any verified license as the full bundle, whatever its tier.
  esteh_5k: {
    id: "esteh_5k",
    amountIdr: 5000,
    label: "Es Teh Manis",
    description: "MonevWidget Supporter Tier: Es Teh Manis (Rp5.000)",
    unlockedThemes: ["pixel_cat"],
    legacy: true,
  },
  kopi_10k: {
    id: "kopi_10k",
    amountIdr: 10000,
    label: "Kopi Susu",
    description: "MonevWidget Supporter Tier: Kopi Susu (Rp10.000)",
    unlockedThemes: ALL_PAID_THEMES,
  },
  // Legacy tier: same reason as esteh_5k.
  paket_25k: {
    id: "paket_25k",
    amountIdr: 25000,
    label: "Paket Traktir",
    description: "MonevWidget Supporter Tier: Paket Traktir (Rp25.000)",
    unlockedThemes: ALL_PAID_THEMES,
    legacy: true,
  },
};

const HEX_SHA256_REGEX = /^[0-9a-fA-F]{64}$/;
const SAFE_USER_HASH_REGEX = /^[a-zA-Z0-9_-]{16,128}$/;

export function getTierDefinition(tier: unknown): TierDefinition | null {
  if (typeof tier !== "string") {
    return null;
  }
  if (Object.prototype.hasOwnProperty.call(DONATION_TIERS, tier)) {
    return DONATION_TIERS[tier as DonationTier];
  }
  return null;
}

/**
 * Validates and normalizes `user_hash` (SHA-256 of participant ID).
 * 64-char hex strings are normalized to lowercase for consistent binding.
 */
export function normalizeUserHash(value: unknown): string | null {
  if (typeof value !== "string") {
    return null;
  }
  const trimmed = value.trim();
  if (!SAFE_USER_HASH_REGEX.test(trimmed)) {
    return null;
  }
  if (HEX_SHA256_REGEX.test(trimmed)) {
    return trimmed.toLowerCase();
  }
  return trimmed;
}
