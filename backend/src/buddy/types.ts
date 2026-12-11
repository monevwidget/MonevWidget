export const FREE_FRIEND_LIMIT = 5;
/**
 * Deliberately a number, not "unlimited": `GET /friends` reads one KV key per friend, a single Worker invocation may make
 * at most 1,000 requests to external services, and the free tier allows 100,000 reads per day shared with donation
 * polling. An unbounded list would start failing past ~995 friends and burn the shared read budget long before that.
 * Raising this further only makes sense together with a store that fetches every status in one query (D1).
 */
export const SUPPORTER_FRIEND_LIMIT = 200;
export const MAX_PENDING_REQUESTS = 10;
export const PENDING_REQUEST_TTL_MS = 7 * 24 * 60 * 60 * 1000;
/** A status that is not refreshed for 48h disappears, so a stale "FILLED" never lingers. */
export const STATUS_TTL_SECONDS = 172_800;

export const BUDDY_STATUSES = ["FILLED", "NOT_FILLED", "HOLIDAY", "REVISION"] as const;
export type BuddyStatus = (typeof BUDDY_STATUSES)[number];

/** Public handle (the invite code) plus the hash of the device secret. No Monev identifier is ever stored. */
export interface BuddyIdentity {
  handle: string;
  secret_hash: string;
  nickname: string;
  supporter: boolean;
  created_at: string;
}

export interface FriendEntry {
  handle: string;
  nickname: string;
}

export interface PendingRequest {
  from: string;
  nickname: string;
  at: string;
}

export interface BuddyNetwork {
  friends: FriendEntry[];
  pending: PendingRequest[];
}

export interface BuddyStatusRecord {
  date: string;
  status: BuddyStatus;
  streak: number;
  updated_at: string;
}

export function friendLimitFor(identity: Pick<BuddyIdentity, "supporter">): number {
  return identity.supporter ? SUPPORTER_FRIEND_LIMIT : FREE_FRIEND_LIMIT;
}
