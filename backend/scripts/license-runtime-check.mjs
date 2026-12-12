#!/usr/bin/env node
// Runs the v2 license routes inside the real runtime (`wrangler dev`, workerd) with throwaway keys.
// The vitest suite proves the logic on Node; this proves the encoding, the KV round trip and the
// rate limiting binding behave the same in workerd. Recipe: README, "Real-runtime check".
//
//   node scripts/license-runtime-check.mjs gen                 throwaway keys -> E2E_DIR/e2e.env, e2e_tokens.json
//   node scripts/license-runtime-check.mjs check               refusal paths, needs no stored transaction
//   node scripts/license-runtime-check.mjs seed                E2E_DIR/record-live.json, a paid v2 transaction
//   node scripts/license-runtime-check.mjs revoke <in> <out>   the same record with revoked_at
//   node scripts/license-runtime-check.mjs happy               renewal, supporter status, moving; needs the seed
//   node scripts/license-runtime-check.mjs revoked             after the revoked record was stored
//
//   E2E_BASE  Worker to call, default http://127.0.0.1:8787
//   E2E_DIR   where the keys and records go, default <os tmpdir>/monevwidget-license-check
import { createPrivateKey, generateKeyPairSync, sign as nodeSign } from "node:crypto";
import { mkdirSync, writeFileSync, readFileSync } from "node:fs";
import { tmpdir } from "node:os";

const DIR = `${(process.env.E2E_DIR ?? `${tmpdir()}/monevwidget-license-check`).replace(/\/+$/, "")}/`;
mkdirSync(DIR, { recursive: true });
const BASE = process.env.E2E_BASE ?? "http://127.0.0.1:8787";
const TX = "e2e-tx-000001";
/** `check` must never meet a stored record, so it names a transaction nothing seeds. */
const TX_CHECK = "e2e-tx-000000";
const HASH = "a".repeat(64);
const TIER = "kopi_10k";
const DAY_MS = 86_400_000;

const toB64 = (buf) => Buffer.from(buf).toString("base64");
const toB64u = (buf) => Buffer.from(buf).toString("base64url");
/** The public half the way the app sends it: the uncompressed point, without SPKI header and without the 0x04. */
const pointOf = (keyPair) => keyPair.publicKey.export({ type: "spki", format: "der" }).subarray(27).toString("base64url");
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** Same fixed-layout DER read the app does: SEQUENCE { INTEGER r, INTEGER s } -> r || s. */
function derToP1363(der) {
  let o = 2;
  const rLen = der[o + 1];
  const r = der.subarray(o + 2, o + 2 + rLen);
  o = o + 2 + rLen;
  const sLen = der[o + 1];
  const s = der.subarray(o + 2, o + 2 + sLen);
  const fit = (input) => {
    let start = 0;
    while (start < input.length - 1 && input[start] === 0) start += 1;
    const out = Buffer.alloc(32);
    input.copy(out, 32 - (input.length - start), start);
    return out;
  };
  return Buffer.concat([fit(r), fit(s)]);
}

const readEnv = () => Object.fromEntries(readFileSync(`${DIR}e2e.env`, "utf8").trim().split("\n").map((l) => l.split("=")));
const readTokens = () => JSON.parse(readFileSync(`${DIR}e2e_tokens.json`, "utf8"));

async function edPrivate() {
  const { PKCS8 } = readEnv();
  return crypto.subtle.importKey("pkcs8", Buffer.from(PKCS8, "base64"), { name: "Ed25519" }, false, ["sign"]);
}

/** Signs exactly like the Worker: Ed25519 over the bytes of the base64url payload string. */
async function signToken(ed, payload) {
  const body = Buffer.from(JSON.stringify(payload)).toString("base64url");
  const sig = await crypto.subtle.sign("Ed25519", ed, Buffer.from(body));
  return `${body}.${toB64u(sig)}`;
}

/** Checks a token the Worker minted against the throwaway public key, the way the app does. */
async function verifyToken(token) {
  const { PUB } = readEnv();
  const [body, sig] = token.split(".");
  const key = await crypto.subtle.importKey("raw", Buffer.from(PUB, "base64"), { name: "Ed25519" }, false, ["verify"]);
  const ok = await crypto.subtle.verify("Ed25519", key, Buffer.from(sig, "base64url"), Buffer.from(body));
  return ok ? JSON.parse(Buffer.from(body, "base64url").toString("utf8")) : null;
}

const message = (purpose, reference, ts) => `monevwidget-license-v2:${purpose}:${reference}:${ts}`;
const prove = (privateKey, msg) => toB64u(derToP1363(nodeSign("sha256", Buffer.from(msg, "utf8"), privateKey)));

async function post(path, body, headers = {}) {
  const res = await fetch(`${BASE}${path}`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...headers },
    body: JSON.stringify(body),
  });
  return { status: res.status, json: await res.json().catch(() => null) };
}

function makeReport() {
  const results = [];
  return {
    expect(name, got, want) {
      results.push({ name, ok: JSON.stringify(got) === JSON.stringify(want), got, want });
    },
    finish() {
      for (const r of results) {
        console.log(`${r.ok ? "ok  " : "FAIL"} ${r.name}${r.ok ? "" : `\n      got  ${JSON.stringify(r.got)}\n      want ${JSON.stringify(r.want)}`}`);
      }
      const failed = results.filter((r) => !r.ok).length;
      console.log(`RESULT: ${failed === 0 ? "PASS" : "FAIL"} (${results.length - failed}/${results.length})`);
      if (failed > 0) process.exitCode = 1;
    },
  };
}

async function gen() {
  const ed = await crypto.subtle.generateKey({ name: "Ed25519" }, true, ["sign", "verify"]);
  const ec = generateKeyPairSync("ec", { namedCurve: "P-256" });
  writeFileSync(`${DIR}e2e.env`, [
    `PKCS8=${toB64(await crypto.subtle.exportKey("pkcs8", ed.privateKey))}`,
    `PUB=${toB64(await crypto.subtle.exportKey("raw", ed.publicKey))}`,
    ``,
  ].join("\n"));
  writeFileSync(`${DIR}e2e_tokens.json`, JSON.stringify({
    deviceKey: pointOf(ec),
    devicePrivate: ec.privateKey.export({ type: "pkcs8", format: "pem" }).toString(),
  }));
  console.log("keys written");
}

const claimsV1 = () => ({ user_hash: HASH, tier: TIER, unlocked_themes: ["pixel_cat"], issued_at: "2026-12-12T00:00:00.000Z" });
const claimsV2 = (deviceKey, tx = TX) => ({ ...claimsV1(), v: 2, tx, device_key: deviceKey, expires_at: "2027-01-11T00:00:00.000Z" });

async function seed() {
  const tokens = readTokens();
  const record = {
    transaction_id: TX,
    user_hash: HASH,
    tier: TIER,
    amount: 10000,
    currency: "IDR",
    status: "PAID",
    mayar_id: null,
    mayar_transaction_id: null,
    qris_payload: null,
    qris_image_url: null,
    payment_url: null,
    created_at: "2026-12-12T00:00:00.000Z",
    expires_at: "2026-12-12T01:00:00.000Z",
    paid_at: "2026-12-12T00:01:00.000Z",
    unlocked_themes: ["pixel_cat"],
    license_token: await signToken(await edPrivate(), claimsV2(tokens.deviceKey)),
    device_key: tokens.deviceKey,
  };
  writeFileSync(`${DIR}record-live.json`, JSON.stringify(record));
  console.log("record-live.json written");
}

/** Marks a stored record as withdrawn, the way a refund is handled by hand. */
function revoke(input, output) {
  const record = JSON.parse(readFileSync(input, "utf8"));
  record.revoked_at = new Date().toISOString();
  writeFileSync(output, JSON.stringify(record));
  console.log(`revoked_at = ${record.revoked_at}`);
}

/** Negative paths, against a transaction that was never stored. Uses most of a minute's refresh budget, so give it its own minute. */
async function check() {
  const r = makeReport();
  const tokens = readTokens();
  const ed = await edPrivate();
  const deviceReal = createPrivateKey(tokens.devicePrivate);
  const deviceOther = generateKeyPairSync("ec", { namedCurve: "P-256" }).privateKey;
  const v1 = await signToken(ed, claimsV1());
  const v2 = await signToken(ed, claimsV2(tokens.deviceKey, TX_CHECK));

  const health = await fetch(`${BASE}/health`);
  r.expect("health", health.status, 200);
  r.expect("health.rate_limit", (await health.json()).rate_limit, true);
  r.expect("GET refresh -> 405", (await fetch(`${BASE}/api/license/refresh`)).status, 405);
  r.expect("refresh without token", (await post("/api/license/refresh", {})).json?.error, "invalid_license");
  r.expect("refresh tampered token", (await post("/api/license/refresh", { license_token: `${v2.slice(0, -4)}AAAA` })).json?.error, "invalid_license");
  r.expect("refresh v1 -> legacy", (await post("/api/license/refresh", { license_token: v1 })).json, { legacy: true, license_token: null, expires_at: null });

  const ts = Date.now();
  const good = await post("/api/license/refresh", { license_token: v2, ts, sig: prove(deviceReal, message("refresh", TX_CHECK, ts)) });
  r.expect("refresh v2, real device proof, no such transaction -> 410", [good.status, good.json?.error], [410, "license_revoked"]);
  const thief = await post("/api/license/refresh", { license_token: v2, ts, sig: prove(deviceOther, message("refresh", TX_CHECK, ts)) });
  r.expect("refresh v2, a copy of the token on another phone -> 403", [thief.status, thief.json?.error], [403, "invalid_device_proof"]);
  const stale = await post("/api/license/refresh", { license_token: v2, ts: ts - 600_000, sig: prove(deviceReal, message("refresh", TX_CHECK, ts - 600_000)) });
  r.expect("refresh v2, proof from 10 minutes ago -> 400", [stale.status, stale.json?.error], [400, "stale_proof"]);

  const rts = Date.now();
  const unknown = await post("/api/license/restore", { reference: TX_CHECK, user_hash: HASH, device_key: tokens.deviceKey, ts: rts, sig: prove(deviceReal, message("restore", TX_CHECK, rts)) });
  r.expect("restore, unknown reference -> 404", [unknown.status, unknown.json?.error], [404, "license_not_found"]);
  const badProof = await post("/api/license/restore", { reference: TX_CHECK, user_hash: HASH, device_key: tokens.deviceKey, ts: rts, sig: prove(deviceOther, message("restore", TX_CHECK, rts)) });
  r.expect("restore, proof by another key -> 403", [badProof.status, badProof.json?.error], [403, "invalid_device_proof"]);

  let limited = 0;
  for (let i = 0; i < 8; i += 1) {
    if ((await post("/api/license/refresh", { license_token: v1 })).status === 429) limited += 1;
  }
  r.expect("8 more refreshes from one IP -> the limiter answers 429", limited > 0, true);
  r.finish();
}

/**
 * The paths that need a stored, paid transaction (seed it first): renewal, supporter status, moving.
 * Bucket budget for one minute: 3 refreshes, 4 registrations, 6 restores.
 */
async function happy() {
  const r = makeReport();
  const tokens = readTokens();
  const ed = await edPrivate();
  const phone = createPrivateKey(tokens.devicePrivate);
  const seeded = await signToken(ed, claimsV2(tokens.deviceKey));
  const restoreBody = (pair, ts) => ({
    reference: TX,
    user_hash: HASH,
    device_key: pointOf(pair),
    ts,
    sig: prove(pair.privateKey, message("restore", TX, ts)),
  });
  const renew = async (token, key) => {
    const ts = Date.now();
    return post("/api/license/refresh", { license_token: token, ts, sig: prove(key, message("refresh", TX, ts)) });
  };

  // A. Renew
  let a = await renew(seeded, phone);
  if (a.status === 429) {
    await sleep(61_000); // the previous run's requests are still inside the limiter's minute
    a = await renew(seeded, phone);
  }
  const before = Date.now();
  r.expect("A1 renew -> 200", [a.status, a.json?.legacy], [200, false]);
  r.expect("A1 hands back a different token", [typeof a.json?.license_token, a.json?.license_token !== seeded], ["string", true]);
  const minted = a.json?.license_token ? await verifyToken(a.json.license_token) : null;
  r.expect("A2 the new token verifies with the public key, as v2 for this phone", minted && {
    v: minted.v, tx: minted.tx, device_key: minted.device_key, tier: minted.tier, user_hash: minted.user_hash,
  }, { v: 2, tx: TX, device_key: tokens.deviceKey, tier: TIER, user_hash: HASH });
  r.expect("A2 carries the tier's current theme list", minted?.unlocked_themes?.length, 4);
  const daysAhead = minted?.expires_at ? (Date.parse(minted.expires_at) - before) / DAY_MS : null;
  r.expect("A3 expires_at is about 30 days ahead", daysAhead !== null && Math.abs(daysAhead - 30) < 0.01, true);
  const tokenA = a.json?.license_token;

  // B. Supporter status for the friend feature. Register never refuses a license: the account is
  // created, and `supporter` in the answer says whether the license counted.
  const bts = Date.now();
  const registered = await post("/api/buddy/register", { nickname: "e2e-v2-phone", license_token: tokenA, device_ts: bts, device_sig: prove(phone, message("buddy", TX, bts)) });
  r.expect("B1 register with v2 token + proof from the bound phone -> 201, supporter", [registered.status, registered.json?.supporter], [201, true]);
  const stranger = generateKeyPairSync("ec", { namedCurve: "P-256" });
  const copied = await post("/api/buddy/register", { nickname: "e2e-v2-copy", license_token: tokenA, device_ts: bts, device_sig: prove(stranger.privateKey, message("buddy", TX, bts)) });
  r.expect("B2 the same token, proof from another phone -> 201, not a supporter", [copied.status, copied.json?.supporter], [201, false]);
  const noProof = await post("/api/buddy/register", { nickname: "e2e-v2-noproof", license_token: tokenA });
  r.expect("B3 v2 token without proof -> 201, not a supporter", [noProof.status, noProof.json?.supporter], [201, false]);
  const legacy = await post("/api/buddy/register", { nickname: "e2e-v1-phone", license_token: await signToken(ed, claimsV1()) });
  r.expect("B4 v1 token still makes a supporter -> 201, supporter", [legacy.status, legacy.json?.supporter], [201, true]);

  // B5, B6. Attaching a license later goes through /profile, and there the refusal is an error.
  const as = (account) => ({ Authorization: `Buddy ${account.json?.handle}.${account.json?.secret}` });
  const pts = Date.now();
  const attachCopied = await post("/api/buddy/profile", { license_token: tokenA, device_ts: pts, device_sig: prove(stranger.privateKey, message("buddy", TX, pts)) }, as(copied));
  r.expect("B5 /profile with a copied token -> 403", [attachCopied.status, attachCopied.json?.error], [403, "invalid_device_proof"]);
  const pts2 = Date.now();
  const attachReal = await post("/api/buddy/profile", { license_token: tokenA, device_ts: pts2, device_sig: prove(phone, message("buddy", TX, pts2)) }, as(copied));
  r.expect("B6 /profile with the bound phone's proof -> 200, supporter", [attachReal.status, attachReal.json?.supporter], [200, true]);

  // C. Moving: five allowed, the sixth refused
  const movers = Array.from({ length: 6 }, () => generateKeyPairSync("ec", { namedCurve: "P-256" }));
  const moveStatuses = [];
  let lastToken = null;
  for (const [i, pair] of movers.entries()) {
    const move = await post("/api/license/restore", restoreBody(pair, Date.now()));
    moveStatuses.push(move.status);
    if (i === 4) lastToken = move.json?.license_token;
  }
  r.expect("C1 moves 1-5 -> 200, move 6 -> 409", moveStatuses, [200, 200, 200, 200, 200, 409]);
  const moved = lastToken ? await verifyToken(lastToken) : null;
  r.expect("C2 the token after move 5 is bound to the fifth phone", moved?.device_key, pointOf(movers[4]));

  // D. The phone that was left behind
  const oldPhone = await renew(tokenA, phone);
  r.expect("D1 the previous phone renewing its old token -> 410 license_moved", [oldPhone.status, oldPhone.json?.error], [410, "license_moved"]);
  const newPhone = await renew(lastToken, movers[4].privateKey);
  r.expect("D2 the fifth phone renews -> 200", [newPhone.status, newPhone.json?.legacy], [200, false]);

  writeFileSync(`${DIR}e2e_state.json`, JSON.stringify({
    token: newPhone.json?.license_token,
    phone: movers[4].privateKey.export({ type: "pkcs8", format: "pem" }).toString(),
    phoneKey: pointOf(movers[4]),
    finishedAt: Date.now(),
  }));
  r.finish();
}

/** Run after `revoked_at` was added to the stored record. Waits out the limiter's minute on its own. */
async function revoked() {
  const state = JSON.parse(readFileSync(`${DIR}e2e_state.json`, "utf8"));
  const waitMs = 61_000 - (Date.now() - state.finishedAt);
  if (waitMs > 0) await sleep(waitMs);
  const r = makeReport();
  const phone = createPrivateKey(state.phone);
  const ts = Date.now();
  const refresh = await post("/api/license/refresh", { license_token: state.token, ts, sig: prove(phone, message("refresh", TX, ts)) });
  r.expect("E1 a withdrawn license does not renew -> 410", [refresh.status, refresh.json?.error], [410, "license_revoked"]);
  const newcomer = generateKeyPairSync("ec", { namedCurve: "P-256" });
  const rts = Date.now();
  const move = await post("/api/license/restore", { reference: TX, user_hash: HASH, device_key: pointOf(newcomer), ts: rts, sig: prove(newcomer.privateKey, message("restore", TX, rts)) });
  r.expect("E2 a withdrawn license does not move -> 410", [move.status, move.json?.error], [410, "license_revoked"]);
  const bts = Date.now();
  const friend = await post("/api/buddy/register", { nickname: "e2e-withdrawn", license_token: state.token, device_ts: bts, device_sig: prove(phone, message("buddy", TX, bts)) });
  r.expect("E3 a withdrawn license no longer makes a supporter -> 201, not a supporter", [friend.status, friend.json?.supporter], [201, false]);
  r.finish();
}

const mode = process.argv[2];
if (mode === "gen") await gen();
else if (mode === "seed") await seed();
else if (mode === "revoke") revoke(process.argv[3], process.argv[4]);
else if (mode === "check") await check();
else if (mode === "happy") await happy();
else if (mode === "revoked") await revoked();
else {
  console.log("modes: gen | seed | revoke <in> <out> | check | happy | revoked");
  process.exitCode = 2;
}
