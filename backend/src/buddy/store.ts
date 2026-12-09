import type { KVStore } from "../types.js";
import {
  STATUS_TTL_SECONDS,
  type BuddyIdentity,
  type BuddyNetwork,
  type BuddyStatusRecord,
} from "./types.js";

const IDENTITY_PREFIX = "buddy:id:";
const NETWORK_PREFIX = "buddy:net:";
const STATUS_PREFIX = "buddy:st:";

/**
 * Buddy persistence over the generic {@link KVStore}. Everything lives under its own key prefixes and the API
 * uses no `list()`, so moving this to D1 later only means replacing this class.
 *
 * Keys are split by writer so a friend's request never overwrites the owner's own status update:
 * identity and status are written by the owner only; the network record (friends + pending) is written by
 * the owner and, rarely, by someone sending a request or accepting one.
 */
export class BuddyStore {
  constructor(private readonly kv: KVStore) {}

  private async getJson<T>(key: string): Promise<T | null> {
    const raw = await this.kv.get(key);
    if (!raw) {
      return null;
    }
    try {
      return JSON.parse(raw) as T;
    } catch {
      return null;
    }
  }

  getIdentity(handle: string): Promise<BuddyIdentity | null> {
    return this.getJson<BuddyIdentity>(IDENTITY_PREFIX + handle);
  }

  putIdentity(identity: BuddyIdentity): Promise<void> {
    return this.kv.put(IDENTITY_PREFIX + identity.handle, JSON.stringify(identity));
  }

  deleteIdentity(handle: string): Promise<void> {
    return this.kv.delete(IDENTITY_PREFIX + handle);
  }

  async getNetwork(handle: string): Promise<BuddyNetwork> {
    const stored = await this.getJson<Partial<BuddyNetwork>>(NETWORK_PREFIX + handle);
    return {
      friends: Array.isArray(stored?.friends) ? stored.friends : [],
      pending: Array.isArray(stored?.pending) ? stored.pending : [],
    };
  }

  putNetwork(handle: string, network: BuddyNetwork): Promise<void> {
    return this.kv.put(NETWORK_PREFIX + handle, JSON.stringify(network));
  }

  deleteNetwork(handle: string): Promise<void> {
    return this.kv.delete(NETWORK_PREFIX + handle);
  }

  getStatus(handle: string): Promise<BuddyStatusRecord | null> {
    return this.getJson<BuddyStatusRecord>(STATUS_PREFIX + handle);
  }

  putStatus(handle: string, record: BuddyStatusRecord): Promise<void> {
    return this.kv.put(STATUS_PREFIX + handle, JSON.stringify(record), {
      expirationTtl: STATUS_TTL_SECONDS,
    });
  }

  deleteStatus(handle: string): Promise<void> {
    return this.kv.delete(STATUS_PREFIX + handle);
  }
}
