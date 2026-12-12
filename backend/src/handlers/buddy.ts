import {
  authenticateBuddy,
  defaultRandomBytes,
  generateHandle,
  generateSecret,
  hashSecret,
  normalizeHandle,
} from "../buddy/auth.js";
import { BuddyStore } from "../buddy/store.js";
import { checkSupporterLicense } from "../buddy/supporter.js";
import {
  BUDDY_STATUSES,
  MAX_PENDING_REQUESTS,
  PENDING_REQUEST_TTL_MS,
  friendLimitFor,
  type BuddyIdentity,
  type BuddyStatus,
  type BuddyStatusRecord,
} from "../buddy/types.js";
import { jsonError, jsonResponse } from "../http.js";
import { enforceRateLimit } from "../rateLimit.js";
import { resolveKVStore } from "../storage/kv.js";
import type { Env, KVStore, RuntimeDeps } from "../types.js";

const DATE_REGEX = /^\d{4}-\d{2}-\d{2}$/;
const NICKNAME_REGEX = /^[\p{L}\p{N} ._'-]{1,24}$/u;
const MAX_REGISTER_ATTEMPTS = 5;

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

function profileJson(identity: Pick<BuddyIdentity, "handle" | "nickname" | "supporter">) {
  return {
    handle: identity.handle,
    nickname: identity.nickname,
    supporter: identity.supporter,
    friend_limit: friendLimitFor(identity),
  };
}

function nowIso(deps: RuntimeDeps): string {
  return new Date(nowIsoMs(deps)).toISOString();
}

function nowIsoMs(deps: RuntimeDeps): number {
  return deps.now ? deps.now() : Date.now();
}

function isFresh(at: string, nowMs: number): boolean {
  const parsed = Date.parse(at);
  return Number.isFinite(parsed) && nowMs - parsed < PENDING_REQUEST_TTL_MS;
}

/** Routes `/api/buddy/*`. Method checks live here so the main router stays small. */
export async function handleBuddy(
  request: Request,
  env: Env,
  deps: RuntimeDeps,
  path: string,
): Promise<Response> {
  let kv;
  try {
    kv = resolveKVStore(env.DONATIONS_KV, deps.kv);
  } catch (err) {
    return jsonError(
      500,
      "server_misconfigured",
      err instanceof Error ? err.message : "KV storage unavailable",
    );
  }
  const store = new BuddyStore(kv);

  const route = path.slice("/api/buddy".length);
  const expectedMethod = route === "/friends" ? "GET" : "POST";
  const known = ["/register", "/profile", "/status", "/friends", "/request", "/respond", "/unlink", "/leave"];
  if (!known.includes(route)) {
    return jsonError(404, "not_found", `Route not found: ${request.method} ${path}`);
  }
  if (request.method !== expectedMethod) {
    return jsonError(405, "method_not_allowed", `Use ${expectedMethod} for ${path}`);
  }

  if (route === "/register") {
    // Register is the one unauthenticated write: cap it before the body is read.
    const limited = await enforceRateLimit(request, env, deps, "buddy:register",
      "Terlalu banyak permintaan. Tunggu 1 menit lalu coba lagi.");
    if (limited) {
      return limited;
    }
    return handleRegister(request, env, deps, store, kv);
  }

  const auth = await authenticateBuddy(request, store);
  if (!auth.ok) {
    return auth.response;
  }
  const me = auth.identity;

  switch (route) {
    case "/profile":
      return handleProfile(request, env, kv, deps, store, me);
    case "/status":
      return handleStatus(request, deps, store, me);
    case "/friends":
      return handleFriends(deps, store, me);
    case "/request":
      return handleRequestFriend(request, deps, store, me);
    case "/respond":
      return handleRespond(request, deps, store, me);
    case "/unlink":
      return handleUnlink(request, store, me);
    default:
      return handleLeave(store, me);
  }
}

async function handleRegister(
  request: Request,
  env: Env,
  deps: RuntimeDeps,
  store: BuddyStore,
  kv: KVStore,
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
  for (let attempt = 0; attempt < MAX_REGISTER_ATTEMPTS; attempt += 1) {
    const candidate = generateHandle(random);
    if (!(await store.getIdentity(candidate))) {
      handle = candidate;
      break;
    }
  }
  if (!handle) {
    return jsonError(503, "handle_unavailable", "Could not allocate an invite code, try again");
  }

  const secret = generateSecret(random);
  const identity: BuddyIdentity = {
    handle,
    secret_hash: await hashSecret(secret),
    nickname,
    supporter: (
      await checkSupporterLicense(env, kv, body.license_token, body, nowIsoMs(deps))
    ).supporter,
    created_at: nowIso(deps),
  };
  await store.putIdentity(identity);

  return jsonResponse({ ...profileJson(identity), secret }, 201);
}

async function handleProfile(
  request: Request,
  env: Env,
  kv: KVStore,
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

  if (updated.nickname !== me.nickname || updated.supporter !== me.supporter) {
    await store.putIdentity(updated);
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

  // Skip the write when nothing changed: free-tier KV allows only 1,000 writes per day.
  const current = await store.getStatus(me.handle);
  if (current && current.date === date && current.status === status && current.streak === streak) {
    return jsonResponse({ ok: true, changed: false });
  }

  const record: BuddyStatusRecord = {
    date,
    status: status as BuddyStatus,
    streak,
    updated_at: nowIso(deps),
  };
  await store.putStatus(me.handle, record);
  return jsonResponse({ ok: true, changed: true });
}

async function handleFriends(deps: RuntimeDeps, store: BuddyStore, me: BuddyIdentity): Promise<Response> {
  const nowMs = deps.now ? deps.now() : Date.now();
  const network = await store.getNetwork(me.handle);
  const friends = await Promise.all(
    network.friends.map(async (friend) => ({
      handle: friend.handle,
      nickname: friend.nickname,
      status: await store.getStatus(friend.handle),
    })),
  );
  return jsonResponse({
    me: profileJson(me),
    friends,
    pending_in: network.pending.filter((p) => isFresh(p.at, nowMs)),
  });
}

async function handleRequestFriend(
  request: Request,
  deps: RuntimeDeps,
  store: BuddyStore,
  me: BuddyIdentity,
): Promise<Response> {
  const body = await readJsonBody(request);
  if (body instanceof Response) {
    return body;
  }
  const code = normalizeHandle(body.code);
  if (!code) {
    return jsonError(400, "invalid_code", "code is not a valid invite code");
  }
  if (code === me.handle) {
    return jsonError(400, "self_request", "You cannot add yourself");
  }

  const target = await store.getIdentity(code);
  if (!target) {
    return jsonError(404, "code_not_found", "No user has this invite code");
  }

  const nowMs = deps.now ? deps.now() : Date.now();
  const myNetwork = await store.getNetwork(me.handle);
  if (myNetwork.friends.some((f) => f.handle === code)) {
    return jsonError(409, "already_friends", "You are already connected");
  }
  if (myNetwork.pending.some((p) => p.from === code && isFresh(p.at, nowMs))) {
    return jsonError(409, "incoming_request_exists", "This user already sent you a request: accept it instead");
  }
  if (myNetwork.friends.length >= friendLimitFor(me)) {
    return jsonError(403, "friend_limit_reached", "Your friend list is full");
  }

  const targetNetwork = await store.getNetwork(code);
  if (targetNetwork.friends.some((f) => f.handle === me.handle)) {
    return jsonError(409, "already_friends", "You are already connected");
  }
  const livePending = targetNetwork.pending.filter((p) => isFresh(p.at, nowMs));
  if (livePending.some((p) => p.from === me.handle)) {
    return jsonError(409, "already_requested", "Request already sent, waiting for the other side to accept");
  }
  if (livePending.length >= MAX_PENDING_REQUESTS) {
    return jsonError(429, "too_many_pending", "This user has too many pending requests");
  }

  livePending.push({ from: me.handle, nickname: me.nickname, at: nowIso(deps) });
  await store.putNetwork(code, { friends: targetNetwork.friends, pending: livePending });
  return jsonResponse({ ok: true, to: { handle: target.handle, nickname: target.nickname } }, 201);
}

async function handleRespond(
  request: Request,
  deps: RuntimeDeps,
  store: BuddyStore,
  me: BuddyIdentity,
): Promise<Response> {
  const body = await readJsonBody(request);
  if (body instanceof Response) {
    return body;
  }
  const from = normalizeHandle(body.from);
  if (!from || typeof body.accept !== "boolean") {
    return jsonError(400, "invalid_request", "from (invite code) and accept (boolean) are required");
  }

  const nowMs = deps.now ? deps.now() : Date.now();
  const myNetwork = await store.getNetwork(me.handle);
  // A request older than the 7-day TTL no longer exists, even though its record may still be stored.
  const pending = myNetwork.pending.find((p) => p.from === from && isFresh(p.at, nowMs));
  if (!pending) {
    return jsonError(404, "request_not_found", "No pending request from this user");
  }
  const remaining = myNetwork.pending.filter((p) => p.from !== from && isFresh(p.at, nowMs));

  if (!body.accept) {
    await store.putNetwork(me.handle, { friends: myNetwork.friends, pending: remaining });
    return jsonResponse({ ok: true, accepted: false });
  }

  const requester = await store.getIdentity(from);
  if (!requester) {
    await store.putNetwork(me.handle, { friends: myNetwork.friends, pending: remaining });
    return jsonError(404, "requester_gone", "That user no longer exists");
  }
  // Both lists must have room; checking only one side would let a full list grow past its cap.
  if (myNetwork.friends.length >= friendLimitFor(me)) {
    return jsonError(403, "friend_limit_reached", "Your friend list is full");
  }
  const requesterNetwork = await store.getNetwork(from);
  if (requesterNetwork.friends.length >= friendLimitFor(requester)) {
    return jsonError(403, "requester_limit_reached", "The other user's friend list is full");
  }

  const myFriends = myNetwork.friends.filter((f) => f.handle !== from);
  myFriends.push({ handle: requester.handle, nickname: requester.nickname });
  const theirFriends = requesterNetwork.friends.filter((f) => f.handle !== me.handle);
  theirFriends.push({ handle: me.handle, nickname: me.nickname });

  await store.putNetwork(me.handle, { friends: myFriends, pending: remaining });
  await store.putNetwork(from, {
    friends: theirFriends,
    pending: requesterNetwork.pending.filter((p) => p.from !== me.handle),
  });
  return jsonResponse({ ok: true, accepted: true, friend: { handle: requester.handle, nickname: requester.nickname } });
}

async function handleUnlink(request: Request, store: BuddyStore, me: BuddyIdentity): Promise<Response> {
  const body = await readJsonBody(request);
  if (body instanceof Response) {
    return body;
  }
  const other = normalizeHandle(body.handle);
  if (!other) {
    return jsonError(400, "invalid_code", "handle is not a valid invite code");
  }

  const myNetwork = await store.getNetwork(me.handle);
  if (myNetwork.friends.some((f) => f.handle === other)) {
    await store.putNetwork(me.handle, {
      friends: myNetwork.friends.filter((f) => f.handle !== other),
      pending: myNetwork.pending,
    });
  }
  // Remove the other direction too so the link can never survive on one side only.
  const otherNetwork = await store.getNetwork(other);
  if (otherNetwork.friends.some((f) => f.handle === me.handle)) {
    await store.putNetwork(other, {
      friends: otherNetwork.friends.filter((f) => f.handle !== me.handle),
      pending: otherNetwork.pending,
    });
  }
  return jsonResponse({ ok: true });
}

/** Erases the caller's own records and removes them from every friend's list. */
async function handleLeave(store: BuddyStore, me: BuddyIdentity): Promise<Response> {
  const myNetwork = await store.getNetwork(me.handle);
  for (const friend of myNetwork.friends) {
    const theirs = await store.getNetwork(friend.handle);
    if (theirs.friends.some((f) => f.handle === me.handle)) {
      await store.putNetwork(friend.handle, {
        friends: theirs.friends.filter((f) => f.handle !== me.handle),
        pending: theirs.pending,
      });
    }
  }
  await store.deleteNetwork(me.handle);
  await store.deleteStatus(me.handle);
  await store.deleteIdentity(me.handle);
  return jsonResponse({ ok: true });
}
