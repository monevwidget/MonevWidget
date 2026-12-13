import {
  DEFAULT_THEME_ID,
  STATUS_TTL_SECONDS,
  resolveAllowedThemeId,
  seatLimitFor,
  type BuddyGroup,
  type BuddyGroupMember,
  type BuddyIdentity,
  type BuddyStatus,
  type BuddyStatusRecord,
  type CanonicalThemeId,
} from "./types.js";

interface BuddyRow {
  handle: string;
  secret_hash: string;
  nickname: string;
  supporter: number;
  theme_id: string;
  date: string | null;
  status: string | null;
  streak: number | null;
  status_updated_at: string | null;
  created_at: string;
}

interface GroupRow {
  group_id: string;
  owner_handle: string;
  name: string;
  seat_limit: number;
  created_at: string;
}

interface MemberJoinRow {
  group_id: string;
  handle: string;
  nickname: string;
  supporter: number;
  theme_id: string;
  date: string | null;
  status: string | null;
  streak: number | null;
  status_updated_at: string | null;
}

export type JoinGroupOutcome = "joined" | "not_found" | "already_member" | "full";

export function isStatusFresh(updatedAt: string | null, nowMs: number): boolean {
  if (!updatedAt) {
    return false;
  }
  const parsed = Date.parse(updatedAt);
  return Number.isFinite(parsed) && nowMs - parsed < STATUS_TTL_SECONDS * 1000;
}

function toIdentity(row: BuddyRow): BuddyIdentity {
  const supporter = row.supporter === 1;
  return {
    handle: row.handle,
    secret_hash: row.secret_hash,
    nickname: row.nickname,
    supporter,
    theme_id: resolveAllowedThemeId(row.theme_id, supporter),
    created_at: row.created_at,
  };
}

function toStatusRecord(
  row: Pick<MemberJoinRow, "date" | "status" | "streak" | "status_updated_at">,
  nowMs: number,
): BuddyStatusRecord | null {
  if (!row.date || !row.status || !isStatusFresh(row.status_updated_at, nowMs)) {
    return null;
  }
  return {
    date: row.date,
    status: row.status as BuddyStatus,
    streak: row.streak ?? 0,
    updated_at: row.status_updated_at!,
  };
}

export function resolveBuddyDb(binding: D1Database | undefined, override?: D1Database): D1Database {
  if (override) {
    return override;
  }
  if (binding) {
    return binding;
  }
  throw new Error("BUDDY_DB binding is not configured");
}

/**
 * Group & buddy persistence backed by Cloudflare D1 (`BUDDY_DB`).
 * Fetching all groups and member statuses runs in two indexed queries regardless of cohort size (up to 200).
 */
export class BuddyStore {
  constructor(private readonly db: D1Database) {}

  async getIdentity(handle: string): Promise<BuddyIdentity | null> {
    const row = await this.db
      .prepare(
        "SELECT handle, secret_hash, nickname, supporter, theme_id, date, status, streak, status_updated_at, created_at FROM buddies WHERE handle = ?",
      )
      .bind(handle)
      .first<BuddyRow>();
    return row ? toIdentity(row) : null;
  }

  async createIdentity(identity: BuddyIdentity): Promise<void> {
    await this.db
      .prepare(
        "INSERT INTO buddies (handle, secret_hash, nickname, supporter, theme_id, created_at) VALUES (?, ?, ?, ?, ?, ?)",
      )
      .bind(
        identity.handle,
        identity.secret_hash,
        identity.nickname,
        identity.supporter ? 1 : 0,
        resolveAllowedThemeId(identity.theme_id, identity.supporter),
        identity.created_at,
      )
      .run();
  }

  async updateIdentity(updated: BuddyIdentity): Promise<void> {
    const nextTheme = resolveAllowedThemeId(updated.theme_id, updated.supporter);
    const statements: D1PreparedStatement[] = [
      this.db
        .prepare("UPDATE buddies SET nickname = ?, supporter = ?, theme_id = ? WHERE handle = ?")
        .bind(updated.nickname, updated.supporter ? 1 : 0, nextTheme, updated.handle),
    ];
    if (updated.supporter) {
      statements.push(
        this.db
          .prepare("UPDATE groups SET seat_limit = ? WHERE owner_handle = ?")
          .bind(seatLimitFor(updated), updated.handle),
      );
    }
    await this.db.batch(statements);
  }

  async upsertStatusIfChanged(
    handle: string,
    date: string,
    status: BuddyStatus,
    streak: number,
    themeId: CanonicalThemeId,
    updatedAtIso: string,
    nowMs: number,
  ): Promise<boolean> {
    const row = await this.db
      .prepare("SELECT theme_id, date, status, streak, status_updated_at FROM buddies WHERE handle = ?")
      .bind(handle)
      .first<Pick<BuddyRow, "theme_id" | "date" | "status" | "streak" | "status_updated_at">>();
    if (
      row &&
      row.theme_id === themeId &&
      row.date === date &&
      row.status === status &&
      row.streak === streak &&
      isStatusFresh(row.status_updated_at, nowMs)
    ) {
      return false;
    }

    await this.db
      .prepare(
        "UPDATE buddies SET theme_id = ?, date = ?, status = ?, streak = ?, status_updated_at = ? WHERE handle = ?",
      )
      .bind(themeId, date, status, streak, updatedAtIso, handle)
      .run();
    return true;
  }

  async countOwnedGroups(handle: string): Promise<number> {
    const row = await this.db
      .prepare("SELECT COUNT(*) AS cnt FROM groups WHERE owner_handle = ?")
      .bind(handle)
      .first<{ cnt: number }>();
    return Number(row?.cnt ?? 0);
  }

  async countJoinedGroups(handle: string): Promise<number> {
    const row = await this.db
      .prepare("SELECT COUNT(*) AS cnt FROM group_members WHERE handle = ?")
      .bind(handle)
      .first<{ cnt: number }>();
    return Number(row?.cnt ?? 0);
  }

  async getGroupMeta(groupId: string): Promise<GroupRow | null> {
    return this.db
      .prepare("SELECT group_id, owner_handle, name, seat_limit, created_at FROM groups WHERE group_id = ?")
      .bind(groupId)
      .first<GroupRow>();
  }

  async createGroup(params: {
    groupId: string;
    ownerHandle: string;
    name: string;
    seatLimit: number;
    createdAtIso: string;
  }): Promise<void> {
    await this.db.batch([
      this.db
        .prepare("INSERT INTO groups (group_id, owner_handle, name, seat_limit, created_at) VALUES (?, ?, ?, ?, ?)")
        .bind(params.groupId, params.ownerHandle, params.name, params.seatLimit, params.createdAtIso),
      this.db
        .prepare("INSERT INTO group_members (group_id, handle, joined_at) VALUES (?, ?, ?)")
        .bind(params.groupId, params.ownerHandle, params.createdAtIso),
    ]);
  }

  async joinGroupAtomic(groupId: string, handle: string, joinedAtIso: string): Promise<JoinGroupOutcome> {
    const res = await this.db
      .prepare(
        `INSERT INTO group_members (group_id, handle, joined_at)
         SELECT g.group_id, ?, ?
         FROM groups g
         WHERE g.group_id = ?
           AND NOT EXISTS (
             SELECT 1 FROM group_members gm0 WHERE gm0.group_id = g.group_id AND gm0.handle = ?
           )
           AND (
             SELECT COUNT(*) FROM group_members gm WHERE gm.group_id = g.group_id
           ) < g.seat_limit`,
      )
      .bind(handle, joinedAtIso, groupId, handle)
      .run();

    if ((res.meta.changes ?? 0) === 1) {
      return "joined";
    }
    const group = await this.getGroupMeta(groupId);
    if (!group) {
      return "not_found";
    }
    const existing = await this.db
      .prepare("SELECT 1 AS ok FROM group_members WHERE group_id = ? AND handle = ?")
      .bind(groupId, handle)
      .first<{ ok: number }>();
    return existing ? "already_member" : "full";
  }

  async rotateGroupCode(oldCode: string, ownerHandle: string, newCode: string): Promise<boolean> {
    const res = await this.db
      .prepare("UPDATE groups SET group_id = ? WHERE group_id = ? AND owner_handle = ?")
      .bind(newCode, oldCode, ownerHandle)
      .run();
    return (res.meta.changes ?? 0) > 0;
  }

  async leaveGroup(groupId: string, handle: string): Promise<"left" | "not_member" | "not_found"> {
    const group = await this.getGroupMeta(groupId);
    if (!group) {
      return "not_found";
    }
    const membership = await this.db
      .prepare("SELECT 1 AS ok FROM group_members WHERE group_id = ? AND handle = ?")
      .bind(groupId, handle)
      .first<{ ok: number }>();
    if (!membership) {
      return "not_member";
    }

    if (group.owner_handle !== handle) {
      await this.db
        .prepare("DELETE FROM group_members WHERE group_id = ? AND handle = ?")
        .bind(groupId, handle)
        .run();
      return "left";
    }

    const nextOwner = await this.db
      .prepare(
        `SELECT b.handle AS handle, b.supporter AS supporter
         FROM group_members gm
         INNER JOIN buddies b ON b.handle = gm.handle
         WHERE gm.group_id = ? AND gm.handle != ?
         ORDER BY gm.joined_at ASC, gm.handle ASC
         LIMIT 1`,
      )
      .bind(groupId, handle)
      .first<{ handle: string; supporter: number }>();

    if (!nextOwner) {
      await this.db.prepare("DELETE FROM groups WHERE group_id = ?").bind(groupId).run();
      return "left";
    }

    const nextSeatLimit = seatLimitFor({ supporter: nextOwner.supporter === 1 });
    await this.db.batch([
      this.db
        .prepare("DELETE FROM group_members WHERE group_id = ? AND handle = ?")
        .bind(groupId, handle),
      this.db
        .prepare("UPDATE groups SET owner_handle = ?, seat_limit = ? WHERE group_id = ?")
        .bind(nextOwner.handle, nextSeatLimit, groupId),
    ]);
    return "left";
  }

  async getGroupsWithMembers(handle: string, nowMs: number): Promise<BuddyGroup[]> {
    const groupsRes = await this.db
      .prepare(
        `SELECT g.group_id, g.owner_handle, g.name, g.seat_limit, g.created_at
         FROM groups g
         INNER JOIN group_members gm_self ON gm_self.group_id = g.group_id
         WHERE gm_self.handle = ?
         ORDER BY g.created_at ASC, g.group_id ASC`,
      )
      .bind(handle)
      .all<GroupRow>();

    const groupRows = groupsRes.results ?? [];
    if (groupRows.length === 0) {
      return [];
    }

    const placeholders = groupRows.map(() => "?").join(", ");
    const membersRes = await this.db
      .prepare(
        `SELECT gm.group_id, b.handle, b.nickname, b.supporter, b.theme_id, b.date, b.status, b.streak, b.status_updated_at
         FROM group_members gm
         INNER JOIN buddies b ON b.handle = gm.handle
         WHERE gm.group_id IN (${placeholders})
         ORDER BY gm.joined_at ASC, b.handle ASC`,
      )
      .bind(...groupRows.map((g) => g.group_id))
      .all<MemberJoinRow>();

    const membersByGroup = new Map<string, BuddyGroupMember[]>();
    for (const row of membersRes.results ?? []) {
      const list = membersByGroup.get(row.group_id) ?? [];
      list.push({
        handle: row.handle,
        nickname: row.nickname,
        theme_id: resolveAllowedThemeId(row.theme_id, row.supporter === 1) ?? DEFAULT_THEME_ID,
        status: toStatusRecord(row, nowMs),
      });
      membersByGroup.set(row.group_id, list);
    }

    return groupRows.map((g) => ({
      group_id: g.group_id,
      name: g.name,
      owner_handle: g.owner_handle,
      seat_limit: g.seat_limit,
      created_at: g.created_at,
      members: membersByGroup.get(g.group_id) ?? [],
    }));
  }

  async deleteBuddyAndOwnedGroups(handle: string): Promise<void> {
    const owned = await this.db
      .prepare("SELECT group_id FROM groups WHERE owner_handle = ?")
      .bind(handle)
      .all<{ group_id: string }>();

    for (const row of owned.results ?? []) {
      await this.leaveGroup(row.group_id, handle);
    }
    await this.db.prepare("DELETE FROM buddies WHERE handle = ?").bind(handle).run();
  }
}
