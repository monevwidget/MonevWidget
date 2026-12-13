export const FREE_FRIEND_LIMIT = 5;
export const SUPPORTER_FRIEND_LIMIT = 200;
export const MAX_OWNED_GROUPS_FREE = 1;
export const MAX_OWNED_GROUPS_SUPPORTER = 5;
export const MAX_JOINED_GROUPS = 20;
/** A status that is not refreshed for 48h disappears, so a stale "FILLED" never lingers. */
export const STATUS_TTL_SECONDS = 172_800;

export const BUDDY_STATUSES = ["FILLED", "NOT_FILLED", "HOLIDAY", "REVISION"] as const;
export type BuddyStatus = (typeof BUDDY_STATUSES)[number];

export const DEFAULT_THEME_ID = "default_cat";
export const CANONICAL_THEME_IDS = [
  DEFAULT_THEME_ID,
  "moci",
  "chlowie",
  "mbul",
  "cimol",
  "supri",
  "bejo",
  "bleki",
] as const;
export type CanonicalThemeId = (typeof CANONICAL_THEME_IDS)[number];

/** Public handle plus the hash of the device secret and cached profile state in D1. */
export interface BuddyIdentity {
  handle: string;
  secret_hash: string;
  nickname: string;
  supporter: boolean;
  theme_id: CanonicalThemeId;
  created_at: string;
}

export interface BuddyStatusRecord {
  date: string;
  status: BuddyStatus;
  streak: number;
  updated_at: string;
}

export interface BuddyGroupMember {
  handle: string;
  nickname: string;
  theme_id: CanonicalThemeId;
  status: BuddyStatusRecord | null;
}

export interface BuddyGroup {
  group_id: string;
  name: string;
  owner_handle: string;
  seat_limit: number;
  created_at: string;
  members: BuddyGroupMember[];
}

export function seatLimitFor(identity: Pick<BuddyIdentity, "supporter">): number {
  return identity.supporter ? SUPPORTER_FRIEND_LIMIT : FREE_FRIEND_LIMIT;
}

export function ownedGroupLimitFor(identity: Pick<BuddyIdentity, "supporter">): number {
  return identity.supporter ? MAX_OWNED_GROUPS_SUPPORTER : MAX_OWNED_GROUPS_FREE;
}

export function resolveAllowedThemeId(themeId: unknown, supporter: boolean): CanonicalThemeId {
  if (!supporter || typeof themeId !== "string") {
    return DEFAULT_THEME_ID;
  }
  const normalized = themeId.trim().toLowerCase();
  return (CANONICAL_THEME_IDS as readonly string[]).includes(normalized)
    ? (normalized as CanonicalThemeId)
    : DEFAULT_THEME_ID;
}
