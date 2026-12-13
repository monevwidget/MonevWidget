import {
  authenticateBuddy,
  defaultRandomBytes,
  generateHandle,
  generateSecret,
  hashSecret,
  normalizeGroupCode,
} from "../buddy/auth.js";
import { BuddyStore, resolveBuddyDb } from "../buddy/store.js";
import { checkSupporterLicense } from "../buddy/supporter.js";
import {
  BUDDY_STATUSES,
  DEFAULT_THEME_ID,
  MAX_JOINED_GROUPS,
  ownedGroupLimitFor,
  resolveAllowedThemeId,
  seatLimitFor,
  type BuddyIdentity,
  type BuddyStatus,
} from "../buddy/types.js";
import { jsonError, jsonResponse } from "../http.js";
import { enforceRateLimit } from "../rateLimit.js";
import { resolveKVStore } from "../storage/kv.js";
import type { Env, KVStore, RuntimeDeps } from "../types.js";

const DATE_REGEX = /^\d{4}-\d{2}-\d{2}$/;
const NICKNAME_REGEX = /^[\p{L}\p{N} ._'-]{1,24}$/u;
const GROUP_NAME_REGEX = /^[\p{L}\p{N} ._'-]{1,32}$/u;
const MAX_CODE_ALLOC_ATTEMPTS = 5;

const RETIRED_PAIRWISE_ROUTES = new Set(["/friends", "/request", "/respond", "/unlink"]);

type JsonBody = Record<string, unknown>;

async function readJsonBody(request: Request): Promise<JsonBody | Response> {
  try {
    const parsed = await request.json();
    if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
      return jsonError(400, "invalid_request", "Request body must be a JSON object");
    }
    return parsed as JsonBody;
  } catch {
    return jsonError(400, "invalid_json", "Invalid JSON body");
  }
}

/** Trims, collapses spaces and validates a display name. The nickname is the only personal text the server keeps. */
export function normalizeNickname(input: unknown): string | null {
  if (typeof input !== "string") {
    return null;
  }
  const collapsed = input.trim().replace(/\s+/g, " ");
  return NICKNAME_REGEX.test(collapsed) ? collapsed : null;
}

export function normalizeGroupName(input: unknown): string | null {
  if (typeof input !== "string") {
    return null;
  }
  const collapsed = input.trim().replace(/\s+/g, " ");
  return GROUP_NAME_REGEX.test(collapsed) ? collapsed : null;
}

function profileJson(identity: Pick<BuddyIdentity, "handle" | "nickname" | "supporter" | "theme_id">) {
  return {
    handle: identity.handle,
    nickname: identity.nickname,
    supporter: identity.supporter,
    theme_id: identity.theme_id,
    friend_limit: seatLimitFor(identity),
    max_owned_groups: ownedGroupLimitFor(identity),
  };
}

function nowIso(deps: RuntimeDeps): string {
  return new Date(nowIsoMs(deps)).toISOString();
}

function nowIsoMs(deps: RuntimeDeps): number {
  return deps.now ? deps.now() : Date.now();
}

function resolveOptionalKv(env: Env, deps: RuntimeDeps): KVStore | null {
  if (deps.kv || env.DONATIONS_KV) {
    return resolveKVStore(env.DONATIONS_KV, deps.kv);
  }
  return null;
}

/** Routes `/api/buddy/*`. D1 stores buddies, groups, and statuses; KV stays for donations and licenses. */
export async function handleBuddy(
  request: Request,
  env: Env,
  deps: RuntimeDeps,
  path: string,
): Promise<Response> {
  let db;
  try {
    db = resolveBuddyDb(env.BUDDY_DB, deps.buddyDb);
  } catch (err) {
    return jsonError(
      500,
      "server_misconfigured",
      err instanceof Error ? err.message : "BUDDY_DB unavailable",
    );
  }
  const store = new BuddyStore(db);

  const route = path.slice("/api/buddy".length);
  if (RETIRED_PAIRWISE_ROUTES.has(route)) {
    return jsonError(
      410,
      "legacy_friends_retired",
      "Pairwise friend tracking has moved to groups. Please update MonevWidget to continue.",
    );
  }

  const routeMethods: Record<string, "GET" | "POST"> = {
    "/register": "POST",
    "/profile": "POST",
    "/status": "POST",
    "/leave": "POST",
    "/groups": "GET",
    "/groups/create": "POST",
    "/groups/join": "POST",
    "/groups/leave": "POST",
    "/groups/rotate": "POST",
  };
  const expectedMethod = routeMethods[route];
  if (!expectedMethod) {
    return jsonError(404, "not_found", `Route not found: ${request.method} ${path}`);
  }
  if (request.method !== expectedMethod) {
    return jsonError(405, "method_not_allowed", `Use ${expectedMethod} for ${path}`);
  }

  if (route === "/register") {
    const limited = await enforceRateLimit(
      request,
      env,
      deps,
      "buddy:register",
      "Terlalu banyak permintaan. Tunggu 1 menit lalu coba lagi.",
    );
    if (limited) {
      return limited;
    }
    return handleRegister(request, env, deps, store, resolveOptionalKv(env, deps));
  }

  const auth = await authenticateBuddy(request, store);
  if (!auth.ok) {
    return auth.response;
  }
  const me = auth.identity;

  switch (route) {
    case "/profile":
      return handleProfile(request, env, resolveOptionalKv(env, deps), deps, store, me);
    case "/status":
      return handleStatus(request, deps, store, me);
    case "/groups":
      return handleListGroups(deps, store, me);
    case "/groups/create":
      return handleCreateGroup(request, deps, store, me);
    case "/groups/join":
      return handleJoinGroup(request, deps, store, me);
    case "/groups/leave":
      return handleLeaveGroup(request, store, me);
    case "/groups/rotate":
      return handleRotateGroup(request, deps, store, me);
    default:
      return handleLeaveAccount(store, me);
  }
}

async function handleRegister(
  request: Request,
  env: Env,
  deps: RuntimeDeps,
  store: BuddyStore,
  kv: KVStore | null,
): Promise<Response> {
  const body = await readJsonBody(request);
  if (body instanceof Response) {
    return body;
  }
  const nickname = normalizeNickname(body.nickname);
  if (!nickname) {
    return jsonError(
      400,
      "invalid_nickname",
      "nickname must be 1-24 characters: letters, digits, space, dot, dash, underscore or apostrophe",
    );
  }

  const random = deps.randomBytes ?? defaultRandomBytes;
  let handle: string | null = null;
  for (let attempt = 0; attempt < MAX_CODE_ALLOC_ATTEMPTS; attempt += 1) {
    const candidate = generateHandle(random);
    if (!(await store.getIdentity(candidate))) {
      handle = candidate;
      break;
    }
  }
  if (!handle) {
    return jsonError(503, "handle_unavailable", "Could not allocate a user handle, try again");
  }

  const supporter = (
    await checkSupporterLicense(env, kv, body.license_token, body, nowIsoMs(deps))
  ).supporter;
  const secret = generateSecret(random);
  const identity: BuddyIdentity = {
    handle,
    secret_hash: await hashSecret(secret),
    nickname,
    supporter,
    theme_id: resolveAllowedThemeId(body.theme_id, supporter),
    created_at: nowIso(deps),
  };
  await store.createIdentity(identity);

  return jsonResponse({ ...profileJson(identity), secret }, 201);
}

async function handleProfile(
  request: Request,
  env: Env,
  kv: KVStore | null,
  deps: RuntimeDeps,
  store: BuddyStore,
  me: BuddyIdentity,
): Promise<Response> {
  const body = await readJsonBody(request);
  if (body instanceof Response) {
    return body;
  }

  const updated: BuddyIdentity = { ...me };
  if (body.nickname !== undefined) {
    const nickname = normalizeNickname(body.nickname);
    if (!nickname) {
      return jsonError(400, "invalid_nickname", "nickname must be 1-24 valid characters");
    }
    updated.nickname = nickname;
  }
  if (body.license_token !== undefined) {
    const verdict = await checkSupporterLicense(env, kv, body.license_token, body, nowIsoMs(deps));
    if (!verdict.supporter) {
      return jsonError(verdict.status, verdict.error, verdict.message);
    }
    updated.supporter = true;
  }
  if (body.theme_id !== undefined) {
    updated.theme_id = resolveAllowedThemeId(body.theme_id, updated.supporter);
  }

  if (
    updated.nickname !== me.nickname ||
    updated.supporter !== me.supporter ||
    updated.theme_id !== me.theme_id
  ) {
    await store.updateIdentity(updated);
  }
  return jsonResponse(profileJson(updated));
}

async function handleStatus(
  request: Request,
  deps: RuntimeDeps,
  store: BuddyStore,
  me: BuddyIdentity,
): Promise<Response> {
  const body = await readJsonBody(request);
  if (body instanceof Response) {
    return body;
  }
  const { date, status, streak } = body;
  if (typeof date !== "string" || !DATE_REGEX.test(date) || Number.isNaN(Date.parse(date))) {
    return jsonError(400, "invalid_date", "date must be YYYY-MM-DD");
  }
  if (typeof status !== "string" || !(BUDDY_STATUSES as readonly string[]).includes(status)) {
    return jsonError(400, "invalid_status", `status must be one of: ${BUDDY_STATUSES.join(", ")}`);
  }
  if (typeof streak !== "number" || !Number.isInteger(streak) || streak < 0 || streak > 9999) {
    return jsonError(400, "invalid_streak", "streak must be an integer between 0 and 9999");
  }

  const nextThemeId =
    body.theme_id !== undefined
      ? resolveAllowedThemeId(body.theme_id, me.supporter)
      : me.supporter
        ? me.theme_id
        : DEFAULT_THEME_ID;

  const changed = await store.upsertStatusIfChanged(
    me.handle,
    date,
    status as BuddyStatus,
    streak,
    nextThemeId,
    nowIso(deps),
    nowIsoMs(deps),
  );
  return jsonResponse({ ok: true, changed, theme_id: nextThemeId });
}

async function handleListGroups(
  deps: RuntimeDeps,
  store: BuddyStore,
  me: BuddyIdentity,
): Promise<Response> {
  const groups = await store.getGroupsWithMembers(me.handle, nowIsoMs(deps));
  return jsonResponse({
    me: profileJson(me),
    groups,
  });
}

async function handleCreateGroup(
  request: Request,
  deps: RuntimeDeps,
  store: BuddyStore,
  me: BuddyIdentity,
): Promise<Response> {
  const body = await readJsonBody(request);
  if (body instanceof Response) {
    return body;
  }
  const name = normalizeGroupName(body.name);
  if (!name) {
    return jsonError(
      400,
      "invalid_group_name",
      "name must be 1-32 characters: letters, digits, space, dot, dash, underscore or apostrophe",
    );
  }

  const owned = await store.countOwnedGroups(me.handle);
  if (owned >= ownedGroupLimitFor(me)) {
    return jsonError(403, "group_limit_reached", "You have reached your maximum number of owned groups");
  }
  const joined = await store.countJoinedGroups(me.handle);
  if (joined >= MAX_JOINED_GROUPS) {
    return jsonError(403, "too_many_groups", "You have joined too many groups");
  }

  const random = deps.randomBytes ?? defaultRandomBytes;
  let groupId: string | null = null;
  for (let attempt = 0; attempt < MAX_CODE_ALLOC_ATTEMPTS; attempt += 1) {
    const candidate = generateHandle(random);
    if (!(await store.getGroupMeta(candidate))) {
      groupId = candidate;
      break;
    }
  }
  if (!groupId) {
    return jsonError(503, "group_code_unavailable", "Could not allocate a group code, try again");
  }

  const createdAtIso = nowIso(deps);
  const seatLimit = seatLimitFor(me);
  await store.createGroup({
    groupId,
    ownerHandle: me.handle,
    name,
    seatLimit,
    createdAtIso,
  });

  return jsonResponse(
    {
      group: {
        group_id: groupId,
        name,
        owner_handle: me.handle,
        seat_limit: seatLimit,
        created_at: createdAtIso,
        members: [
          {
            handle: me.handle,
            nickname: me.nickname,
            theme_id: me.theme_id,
            status: null,
          },
        ],
      },
    },
    201,
  );
}

async function handleJoinGroup(
  request: Request,
  deps: RuntimeDeps,
  store: BuddyStore,
  me: BuddyIdentity,
): Promise<Response> {
  const body = await readJsonBody(request);
  if (body instanceof Response) {
    return body;
  }
  const groupId = normalizeGroupCode(body.code);
  if (!groupId) {
    return jsonError(400, "invalid_code", "code is not a valid group code");
  }
  const joined = await store.countJoinedGroups(me.handle);
  if (joined >= MAX_JOINED_GROUPS) {
    return jsonError(403, "too_many_groups", "You have joined too many groups");
  }

  const outcome = await store.joinGroupAtomic(groupId, me.handle, nowIso(deps));
  switch (outcome) {
    case "not_found":
      return jsonError(404, "group_not_found", "No group has this code");
    case "already_member":
      return jsonError(409, "already_in_group", "You are already a member of this group");
    case "full":
      return jsonError(403, "group_full", "This group has reached its member capacity");
    case "joined":
      return jsonResponse({ ok: true, group_id: groupId });
  }
}

async function handleLeaveGroup(
  request: Request,
  store: BuddyStore,
  me: BuddyIdentity,
): Promise<Response> {
  const body = await readJsonBody(request);
  if (body instanceof Response) {
    return body;
  }
  const groupId = normalizeGroupCode(body.group_id);
  if (!groupId) {
    return jsonError(400, "invalid_code", "group_id is not a valid group code");
  }

  const outcome = await store.leaveGroup(groupId, me.handle);
  if (outcome === "not_found") {
    return jsonError(404, "group_not_found", "Group not found");
  }
  if (outcome === "not_member") {
    return jsonError(404, "not_in_group", "You are not a member of this group");
  }
  return jsonResponse({ ok: true });
}

async function handleRotateGroup(
  request: Request,
  deps: RuntimeDeps,
  store: BuddyStore,
  me: BuddyIdentity,
): Promise<Response> {
  const body = await readJsonBody(request);
  if (body instanceof Response) {
    return body;
  }
  const oldCode = normalizeGroupCode(body.group_id);
  if (!oldCode) {
    return jsonError(400, "invalid_code", "group_id is not a valid group code");
  }

  const group = await store.getGroupMeta(oldCode);
  if (!group) {
    return jsonError(404, "group_not_found", "Group not found");
  }
  if (group.owner_handle !== me.handle) {
    return jsonError(403, "not_group_owner", "Only the group creator can rotate the invite code");
  }

  const random = deps.randomBytes ?? defaultRandomBytes;
  let nextCode: string | null = null;
  for (let attempt = 0; attempt < MAX_CODE_ALLOC_ATTEMPTS; attempt += 1) {
    const candidate = generateHandle(random);
    if (candidate !== oldCode && !(await store.getGroupMeta(candidate))) {
      nextCode = candidate;
      break;
    }
  }
  if (!nextCode) {
    return jsonError(503, "group_code_unavailable", "Could not allocate a new group code, try again");
  }

  const updated = await store.rotateGroupCode(oldCode, me.handle, nextCode);
  if (!updated) {
    return jsonError(409, "rotate_conflict", "Could not rotate group code, please retry");
  }
  return jsonResponse({ ok: true, old_group_id: oldCode, group_id: nextCode });
}

async function handleLeaveAccount(store: BuddyStore, me: BuddyIdentity): Promise<Response> {
  await store.deleteBuddyAndOwnedGroups(me.handle);
  return jsonResponse({ ok: true });
}
