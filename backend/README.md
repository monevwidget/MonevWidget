# MonevWidget Donation & License Backend (Cloudflare Workers)

Lightweight, zero-bloat Cloudflare Workers (TypeScript) service for **Mayar.id** QRIS donations and offline-verifiable **Ed25519** theme license issuance.

API keys and private signing keys never ship inside the Android APK. The worker creates payments via Mayar.id, verifies incoming webhooks, persists transaction state in Cloudflare KV, and signs compact theme licenses with an Ed25519 private key stored in Worker secrets.

---

## Project Structure

```text
backend/
├── package.json              # Scripts, TypeScript, Vitest, Wrangler
├── tsconfig.json             # Strict TypeScript config targeting Workers types
├── vitest.config.ts          # Vitest configuration
├── wrangler.toml             # Cloudflare Workers & KV configuration
├── .dev.vars.example         # Local wrangler dev secret template
├── scripts/
│   └── keygen.mjs            # Ed25519 keypair generator (PKCS#8, SPKI, Raw 32B)
├── src/
│   ├── index.ts              # Cloudflare Worker fetch entrypoint
│   ├── router.ts             # Route dispatch + CORS headers
│   ├── http.ts               # JSON response & error helpers
│   ├── types.ts              # Env, KVStore, TransactionRecord, LicensePayload types
│   ├── tiers.ts              # Tier definitions & user_hash normalization
│   ├── crypto/ed25519.ts     # Web Crypto Ed25519 key import, signing & verification
│   ├── storage/kv.ts         # KVStore abstraction, CloudflareKVAdapter, InMemoryKVStore
│   ├── mayar/amount.ts       # Shared strict Mayar amount parser
│   ├── mayar/client.ts       # Mayar Headless API V2 client (native QRIS create + status reads)
│   ├── mayar/webhook.ts      # Constant-time token / HMAC-SHA256 webhook verification
│   ├── services/
│   │   └── fulfillment.ts    # Shared idempotent settlement (Ed25519 signing + durable KV)
│   └── handlers/
│       ├── donateCreate.ts   # POST /api/donate/create
│       ├── mayarWebhook.ts   # POST /api/webhook/mayar (verifies GET /transactions/{id})
│       └── donateStatus.ts   # GET /api/donate/status?tx=<id> (+ active polling fallback)
└── test/
    ├── ed25519.test.ts       # Ed25519 formats, Android invariants, tamper rejection
    ├── kv.test.ts            # InMemoryKVStore TTL & CloudflareKVAdapter tests
    ├── mayar.test.ts         # Legacy Mayar client modes & webhook auth tests
    ├── mayarV2.test.ts       # V2 /payments/create native QRIS parser + checkMayarPaymentStatus
    ├── polling.test.ts       # Status polling fallback, cooldown, webhook fail-closed verification
    └── integration.test.ts   # Full create -> webhook -> status -> verify flow
```

---

## Donation Tiers & Unlocked Themes

The app offers a single **supporter bundle**: `kopi_10k` (Rp10.000) unlocks every paid theme. The Android app treats
**any** license that verifies against the Ed25519 public key as the full bundle, whatever its `tier`, so donors who paid
Rp5.000 or Rp25.000 before the bundle keep everything on devices that still hold their token.

| Tier ID | Amount (IDR) | Label | `unlocked_themes` | Status |
|---|---:|---|---|---|
| `kopi_10k` | Rp10.000 | Kopi Susu | `["pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob"]` | current |
| `esteh_5k` | Rp5.000 | Es Teh Manis | `["pixel_cat"]` | legacy (`legacy: true` in `/health`) |
| `paket_25k` | Rp25.000 | Paket Traktir | `["pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob"]` | legacy |

Legacy tiers stay creatable and fulfillable for app versions before the bundle (1.0.3 and older) and for transactions
already pending. Their licenses keep their original theme lists; the current app ignores the list and unlocks all.
Changes to `src/tiers.ts` only take effect after a manual `npm run deploy` (CI runs a dry-run only).

---

## Tracking Teman (`/api/buddy/*`)

Opt-in, mutual friend tracking so interns can see who has filled the daily report. The server keeps only a nickname, the
daily status (`FILLED`, `NOT_FILLED`, `HOLIDAY`, `REVISION`), the streak and the date: no Monev token, id, name or email.

- **Identity:** `POST /api/buddy/register` `{nickname, license_token?}` returns `{handle, secret}` once. `handle` (8 characters,
  shown as `MN-XXXX-XXXX`) is the invite code. Every other call sends `Authorization: Buddy <handle>.<secret>`; only the
  SHA-256 of the secret is stored and compared in constant time.
- **Mutual opt-in:** `POST /request {code}` creates a pending request; the other side must `POST /respond {from, accept}`.
  A status is readable only when both users are in each other's list. `POST /unlink {handle}` removes both sides and
  `POST /leave` erases the account and every link.
- **Reading:** `GET /friends` returns `me`, the friends with their latest status (or `null` once it expired after 48h) and `pending_in`.
- **Writing:** `POST /status {date, status, streak}` writes only when the value changed.
- **Cap:** 5 friends, 200 for supporters. A supporter is a device whose `license_token` verifies against `ED25519_PUBLIC_KEY`
  (set it in `wrangler.toml`; unset means everyone gets the free cap). The cap is checked on both lists when a request is accepted.
  For a v2 license the request must also carry `device_ts` and `device_sig`, the proof described under
  *Version 2* below, and the license must not be revoked or moved. `POST /register` never refuses a license: the account
  is created with the free cap, and `supporter` in the answer says whether the license counted. `POST /profile` answers
  the refusal itself (`400 device_proof_required`, `403 invalid_device_proof`, `410 license_revoked`).
  A v1 license still counts on its signature alone, so it can be copied; the impact is only a longer friend list.
  The supporter cap is a number and not "unlimited" on purpose: `GET /friends` reads one KV key per friend, a single Worker
  invocation may make at most 1,000 requests to external services, and the 100,000 reads per day are shared with donation polling.
  Lifting it further needs a store that fetches every status in one query (D1).

### KV write budget (read before deploying)

Free-tier KV allows 1,000 writes per day ([limits](https://developers.cloudflare.com/kv/platform/limits)), which is probably
shared by the whole account, so buddy traffic competes with donation fulfillment. Writes per action: register 1, request 1,
accept 2, unlink up to 2, status 1 (only on change), donate/create 5 (transaction, two Mayar references, pending pointer, daily counter; a reused one writes
nothing), reads 0. `POST /api/buddy/register` is unauthenticated, so anyone can burn
the daily quota. If the quota is exhausted the Worker answers `503 temporarily_unavailable`; the Mayar webhook is then redelivered
and the app keeps polling, nothing is lost (covered by `test/resilience.test.ts`). Mitigations, cheapest first: the `IP_RATE_LIMITER` binding (6 per minute per IP on `POST /api/buddy/register`),
the Workers Paid plan, or move `src/buddy/store.ts` to D1 (the API does not use `list()`).

### Staging first, then production

Test on a separate Worker so experiments never touch donations or licenses (config: `[env.staging]` in `wrangler.toml`).

```bash
cd backend
npx wrangler login                                        # once, if not logged in
npx wrangler kv namespace create DONATIONS_KV --env staging   # prints an id: paste it into wrangler.toml
npx wrangler deploy --env staging                         # prints the staging URL
curl -s https://<staging-url>/health                      # should list kopi_10k with all four themes
```

Point a test build at it: `./gradlew :app:assembleRelease -PMONEV_DONATION_API_BASE=<staging url> -PMONEV_BUDDY_ENABLED=true`.
Tracking Teman is hidden in the app unless `MONEV_BUDDY_ENABLED` is `true` (CI reads the repository variable of the same name,
default `false`), so an app release can ship before the backend does.

Production checklist, in this order: (1) keep the `[[ratelimits]]` bindings in `wrangler.toml` (they deploy with the Worker; `/health` must say `"rate_limit":true`) and add the
zone rule below if the quota still runs dry, (2) set `ED25519_PUBLIC_KEY` in `wrangler.toml`, (3) `npm run deploy`,
(4) set the GitHub variable `MONEV_BUDDY_ENABLED=true` and release.

### Optional: a rate limiting rule in front of the Worker

The bindings only see requests that reached the Worker. A rule on the zone stops a burst before that, but only on the custom
domain and, on the Free plan, with a 10 second window and a 10 second timeout
([availability](https://developers.cloudflare.com/waf/rate-limiting-rules/#availability)).
Dashboard: `getkala.me` zone, Security, WAF, Rate limiting rules, Create rate limiting rule.

- Rule name: `monevwidget payment endpoints`
- If incoming requests match (Edit expression): `(http.request.uri.path eq "/api/donate/create" or http.request.uri.path eq "/api/buddy/register") and http.request.method eq "POST"`
- With the same characteristics: IP
- Counting toggle: 6 requests, period 10 seconds
- Then take action: Block, for 10 seconds

---

## API Endpoints

### 1. `POST /api/donate/create`

Creates a Mayar.id donation payment and stores a `PENDING` transaction in KV.

**Request JSON:**
```json
{
  "user_hash": "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
  "tier": "kopi_10k"
}
```
- `user_hash`: 16–128 char `[a-zA-Z0-9_-]` identifier (recommended: lowercase 64-char SHA-256 hex of participant ID). 64-char hex inputs are automatically normalized to lowercase.
- `tier`: `kopi_10k` (current). `esteh_5k` and `paket_25k` are legacy but still accepted.

**Response (`201 Created`):**
```json
{
  "transaction_id": "550e8400-e29b-41d4-a716-446655440000",
  "mayar_id": "df65d192-8396-4f9a-b4e5-8244648c07c5",
  "mayar_transaction_id": "ca87fd13-8742-4d48-af33-7de1a417bc34",
  "tier": "kopi_10k",
  "amount": 10000,
  "currency": "IDR",
  "status": "PENDING",
  "qris_payload": "00020101021226670016COM.NOBUBANK.WWW...6304ABCD",
  "qris_image_url": null,
  "payment_url": "https://yourbrand.myr.id/pl/rqp9x2k7m3a",
  "expires_at": "2026-12-08T14:20:00.000Z"
}
```
- `qris_payload` is the native EMVCo QRIS string from Mayar V2 `paymentDetail.qr_code.channel_properties.qr_string` (render it as a QR code in-app). It is `null` when Mayar returns an unknown/malformed `paymentDetail`; the app must then fall back to opening `payment_url`.
- `expires_at` is the earliest valid expiry of the QRIS channel (`channel_properties.expires_at`) and the payment (`data.expiredAt`).
- Mayar returns `429` for a duplicate create (same customer + amount) for ~1 minute; the worker propagates `429` instead of altering the payload.
- **Reuse:** a second create for the same `user_hash` and `tier` while that transaction is still `PENDING` and inside `expires_at` returns it
  again (`200`, `reused: true`, the same `transaction_id` and QR) instead of a second Mayar payment. The pointer is `pending:<user_hash>:<tier>`
  in KV and lapses with the payment TTL; a pointer at a paid or expired transaction is ignored and overwritten.
- **Rate limit:** `6` requests per minute per IP and `30` per minute for everyone, enforced by the `[[ratelimits]]` bindings in `wrangler.toml` (Wrangler 4.36 or newer)
  before the body is read. Over budget answers `429 {"error":"rate_limited"}` with `Retry-After: 60`. Limits are per Cloudflare location
  and approximate, a limiter that fails lets the request through, and without the binding (local dev) nothing is limited.
  An older Wrangler ignores the bindings and deploys without them, so `/health` reports `rate_limit` for the deployed Worker.
  It holds on
  `monevwidget.getkala.me` and on `*.workers.dev` alike, which a zone rule cannot do.
- **Daily cap:** at most `MAX_DAILY_DONATION_CREATES` (default `150`) new invoices per UTC day, counted in
  `quota:create:<date>`. The limiter caps the speed and this caps the day, because the Free plan allows 1,000 KV
  writes a day and an invoice costs five. Over the cap answers `429 {"error":"daily_quota_exceeded"}` with
  `Retry-After` until 00:00 UTC; handing back a live invoice keeps working. The count is read-modify-write, so
  concurrent creates can undercount it a little.

### 2. `POST /api/webhook/mayar`

Receives Mayar payment webhook events, verifies authenticity, validates paid amount (`>= expected`), and then **fails closed**: when `MAYAR_API_KEY` is configured and the stored record has a Mayar `transactionId`, it confirms `GET /hl/v2/transactions/{transactionId}` reports `paid`/`settled` with `amount >= expected` (and a matching `extraData.transaction_id` when echoed) before marking the transaction `PAID` and minting the Ed25519 license via the shared `fulfillPaidTransaction` settlement function.

- Duplicate `payment.received` deliveries are **idempotent** (returns the existing `license_token`, no provider read).
- Non-fulfillment events (e.g., `payment.reminder`) return `200 OK` with `{ "ok": true, "ignored": true }`.
- Unauthenticated requests are rejected with `401` (and missing server webhook config fails closed with `500`).
- Provider says not paid yet -> `409 payment_not_confirmed`; provider underpaid -> `400 amount_mismatch`; provider unreachable/5xx -> `503 verification_unavailable` (so Mayar retries).

### 3. `GET /api/donate/status?tx=<transaction_id>`

Polled by the Android app while the QRIS / payment modal is open.

**Active polling fallback (webhook missed or delayed):** while the transaction is `PENDING` (and not locally expired), `MAYAR_API_KEY` is configured, and a Mayar reference exists, the worker reads the official status from Mayar (`GET /hl/v2/transactions/{mayar_transaction_id}`, or `GET /hl/v2/payments/{mayar_id}` when no transaction ID was returned):
- At most one provider read per transaction every **5 seconds**, enforced by KV key `poll_check:<tx>` = `{ "checked_at_ms": <epoch ms> }` with `expirationTtl: 60` (Cloudflare KV minimum TTL). Polls inside the cooldown return the stored state without calling Mayar (protects the 50 req/min API key budget).
- `paid`/`settled` with `amount >= expected` -> fulfilled immediately through the same `fulfillPaidTransaction` used by the webhook; response is `PAID` with `license_token`.
- `closed`/`expired` -> `EXPIRED` (persisted, no further provider reads).
- `created`/`unpaid`, underpaid, mismatched `extraData.transaction_id`, network errors, or 5xx -> stays `PENDING`.

**Response (`200 OK`, once `PAID`):**
```json
{
  "transaction_id": "550e8400-e29b-41d4-a716-446655440000",
  "user_hash": "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
  "tier": "kopi_10k",
  "amount": 10000,
  "currency": "IDR",
  "status": "PAID",
  "qris_payload": null,
  "qris_image_url": null,
  "payment_url": "https://yourbrand.mayar.shop/invoices/...",
  "created_at": "2026-12-08T13:20:00.000Z",
  "expires_at": "2026-12-08T14:20:00.000Z",
  "paid_at": "2026-12-08T13:21:10.000Z",
  "unlocked_themes": ["pixel_cat", "retro_bot"],
  "license_token": "<payload_b64url>.<signature_b64url>"
}
```
While `PENDING` or `EXPIRED`, `license_token` and `unlocked_themes` are `null`.

### 4. `GET /health`

Returns service health and configured tier metadata.

### 5. `POST /api/license/refresh`

Renews a v2 license (see *Version 2* below). Body: `{ "license_token": "<payload>.<sig>", "ts": <epoch ms>, "sig": "<base64url>" }`.
`ts` must be within 5 minutes of the Worker clock and `sig` must be made by the token's own `device_key`; a copied token is refused with `403 invalid_device_proof`. One KV read, no write.

```json
{ "legacy": false, "license_token": "<new payload>.<sig>", "expires_at": "2027-01-11T13:21:10.000Z" }
```

Errors: `400 invalid_license`, `400 stale_proof`, `403 invalid_device_proof`, `410 license_moved`, `410 license_revoked` (also when the transaction record no longer exists), `429 rate_limited`.

### 6. `POST /api/license/restore`

Moves a paid license to the calling phone after a reinstall or a new device. Body:
`{ "reference": "<transaction id or recovery code>", "user_hash": "<sha256 hex>", "device_key": "<base64url>", "ts": <epoch ms>, "sig": "<base64url>" }`.
The proof message is `monevwidget-license-v2:restore:<reference>:<ts>`, signed by the private half of the `device_key` being bound.

```json
{ "license_token": "<payload>.<sig>", "expires_at": "2027-01-11T13:21:10.000Z" }
```

Errors: `400 invalid_user_hash`, `400 invalid_device_key`, `400 invalid_reference`, `400 stale_proof`, `403 invalid_device_proof`, `404 license_not_found`, `403 license_not_owned` (the transaction belongs to another participant), `409 not_paid`, `409 rebind_limit_reached`, `410 license_revoked`.

Both routes answer `405 method_not_allowed` to anything but `POST`, and are rate limited per IP like the donation routes.

---

## License Token Format & Ed25519 Encoding for Android

### Compact Token Format

```text
<payload_b64url>.<signature_b64url>
```

1. **Encoding:** Unpadded URL-safe Base64 (RFC 4648 §5: alphabet `A-Za-z0-9-_`, no `=` padding).
2. **`payload_b64url`:** `base64url(UTF-8 bytes of compact JSON)`:
   ```json
   {
     "user_hash": "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
     "tier": "kopi_10k",
     "unlocked_themes": ["pixel_cat", "retro_bot"],
     "issued_at": "2026-12-08T13:21:10.000Z"
   }
   ```
3. **Exact Signing Input (CRITICAL):**
   Ed25519 signs the **US-ASCII / UTF-8 bytes of the `payload_b64url` string itself** (the exact substring before `.`, **not** the decoded JSON bytes and **not** including `.`).
   - This lets the Android verifier check the cryptographic signature *before* decoding or JSON-parsing untrusted input.
4. **`signature_b64url`:** `base64url(64-byte raw RFC 8032 Ed25519 signature)`.

### Ed25519 Public Key Encoding for Android

`npm run keygen` prints the public key in both standard representations:

| Format | Length | Details | Recommended Android Library |
|---|---|---|---|
| **Raw 32-byte (`RAW_32B_BASE64` / `RAW_32B_HEX`)** | 32 bytes | Pure Ed25519 `A` point bytes | **Google Tink** (`com.google.crypto.tink:tink-android`, `Ed25519Verify(raw32Bytes)`) — works on **API 26–35** (`minSdk = 26`). |
| **X.509 SPKI DER (`SPKI_DER_BASE64`)** | 44 bytes | 12-byte ASN.1 Ed25519 header (`302a300506032b6570032100`) + 32-byte raw public key | Android built-in JCA `KeyFactory.getInstance("Ed25519")` (**API 33+ only**) or BouncyCastle (**API 26+**). |

Because Android's `minSdk = 26` does **not** have `Ed25519` in built-in JCA below API 33, **embed the 32-byte raw public key (`RAW_32B_BASE64`) with Google Tink** (or extract the trailing 32 bytes from `SPKI_DER_BASE64` after verifying the 12-byte header `302a300506032b6570032100`):

```kotlin
// Android verification reference (Google Tink, API 26+)
val parts = token.split('.')
require(parts.size == 2) { "Malformed license token" }
val payloadB64u = parts[0]
val sigB64u = parts[1]

val rawPublicKey = Base64.getDecoder().decode(EMBEDDED_RAW_32B_BASE64) // 32 bytes
val signature = Base64.getUrlDecoder().decode(sigB64u)                 // 64 bytes
val signingInput = payloadB64u.toByteArray(Charsets.US_ASCII)

val verifier = com.google.crypto.tink.subtle.Ed25519Verify(rawPublicKey)
verifier.verify(signature, signingInput) // throws GeneralSecurityException if invalid

val payloadJson = String(Base64.getUrlDecoder().decode(payloadB64u), Charsets.UTF_8)
val license = Json.decodeFromString<LicensePayload>(payloadJson)
require(license.userHash.equals(currentParticipantSha256Hex, ignoreCase = true))
```

### Version 2: bound to one phone, renewed online

A v1 token is a bearer token: whoever holds a copy is a supporter, forever, and nothing can be taken back.
When `POST /api/donate/create` carries a `device_key` (the app generates a P-256 key pair in the Android Keystore and sends the public half), the license is issued as v2, which adds four fields to the payload above:

```json
{
  "v": 2,
  "tx": "<transaction id>",
  "device_key": "<base64url, the uncompressed P-256 point: 0x04 || x || y, 65 bytes>",
  "expires_at": "2027-01-11T13:21:10.000Z"
}
```

- **`expires_at`** is `LICENSE_TOKEN_TTL_SECONDS` (default 30 days) after issue. The app treats an expired token as *not a supporter until it renews online*. Nothing is deleted from the phone.
- **Refresh:** `POST /api/license/refresh` `{license_token, ts, sig}` hands back a fresh token for the same `tx` and `device_key`. `ts` is the current epoch milliseconds and `sig` proves the caller holds the private half of `device_key`:

  ```text
  message = "monevwidget-license-v2:refresh:<tx>:<ts>"      (UTF-8)
  sig     = base64url( ECDSA-P256-SHA256 signature in IEEE P1363 format: r || s, 64 bytes )
  ```

  A DER signature (`SEQUENCE { INTEGER r, INTEGER s }`) is accepted too. `ts` may differ from the Worker clock by at most 5 minutes.
- **Restore** (`POST /api/license/restore`) moves a license to a new phone, at most `LICENSE_MAX_REBINDS` times (default 5). The proof message uses `restore` and the recovery reference in place of `tx`.
- **Withdrawn:** a transaction marked `revoked_at` (a refund handled by hand in KV) answers `410 license_revoked` on both routes, and the buddy endpoints stop treating it as a supporter.
- **v1 tokens keep working as they are.** They never expire and cannot be revoked. `/api/license/refresh` answers them with `{ "legacy": true, "license_token": null, "expires_at": null }`.

---

## Key Generation

Run the Node key generator (requires Node 20+, tested on Node 23):

```bash
cd backend
npm run keygen
```

It prints:
- `PKCS8_BASE64` -> store **only** as Worker secret `ED25519_PRIVATE_KEY`
- `SPKI_DER_BASE64`, `RAW_32B_BASE64`, `RAW_32B_BASE64URL`, `RAW_32B_HEX` -> embed the public key in the Android app

> Note: `ED25519_PRIVATE_KEY` in the Worker accepts PKCS#8 base64, PKCS#8 PEM, JWK JSON, or raw 32-byte hex/base64 seed (auto-wrapped into PKCS#8 DER for Cloudflare Web Crypto).

---

## Setup, Local Dev & Deployment

### 1. Install Dependencies & Run Tests

```bash
cd backend
npm install
npm run typecheck
npm test
```

### Real-runtime check for the license routes

`npm test` runs on Node. `scripts/license-runtime-check.mjs` runs the same routes inside `wrangler dev` (workerd) with throwaway keys, which is where a key encoding or a rate limiting binding can still differ. It needs an empty local KV: use a scratch `--persist-to`, never `.wrangler/state`. The run takes about three minutes because `happy` and `revoked` wait out the limiter's minute on their own.

```bash
cd backend
export E2E_DIR=$(mktemp -d) PERSIST=$(mktemp -d) E2E_BASE=http://127.0.0.1:8799
NS=$(grep -A2 'binding = "DONATIONS_KV"' wrangler.toml | grep preview_id | cut -d'"' -f2)   # the namespace --local uses
node scripts/license-runtime-check.mjs gen
set -a; . "$E2E_DIR/e2e.env"; set +a
npx wrangler dev --port 8799 --ip 127.0.0.1 --persist-to "$PERSIST" \
  --var "ED25519_PRIVATE_KEY:$PKCS8" --var "ED25519_PUBLIC_KEY:$PUB" --var "MAYAR_API_KEY:test-key" &
until curl -s -m 3 -o /dev/null http://127.0.0.1:8799/health; do sleep 2; done                 # about 30 seconds

node scripts/license-runtime-check.mjs check      # 12 refusals, nothing stored
node scripts/license-runtime-check.mjs seed
npx wrangler kv key put tx:e2e-tx-000001 --namespace-id "$NS" --local --persist-to "$PERSIST" --path "$E2E_DIR/record-live.json"
node scripts/license-runtime-check.mjs happy      # 15 checks: renew, supporter status, five moves, the sixth refused
npx wrangler kv key get tx:e2e-tx-000001 --namespace-id "$NS" --local --persist-to "$PERSIST" > "$E2E_DIR/record.json"
node scripts/license-runtime-check.mjs revoke "$E2E_DIR/record.json" "$E2E_DIR/record-revoked.json"
npx wrangler kv key put tx:e2e-tx-000001 --namespace-id "$NS" --local --persist-to "$PERSIST" --path "$E2E_DIR/record-revoked.json"
node scripts/license-runtime-check.mjs revoked    # 3 checks after the withdrawal

# Stop the dev server by PID. `kill %1` does not reach it: the runtime outlives the job.
L=$(ss -ltnp | grep ":8799" | grep -o "pid=[0-9]*" | head -1 | cut -d= -f2)   # the workerd holding the port
C=$(ps -o ppid= -p "$L" | tr -d ' '); W=$(ps -o ppid= -p "$C" | tr -d ' ')
kill "$W" "$C" $(pgrep -P "$C")                                               # wrapper, cli.js, its workerd and esbuild
ss -ltnp | grep ":8799" || echo "port 8799 is free"
```

### 2. Provision Cloudflare KV

```bash
npx wrangler kv namespace create DONATIONS_KV
npx wrangler kv namespace create DONATIONS_KV --preview
```

Copy the returned `id` and `preview_id` into `wrangler.toml`.

### 3. Configure Local Dev (`.dev.vars`)

```bash
cp .dev.vars.example .dev.vars
# Edit .dev.vars with Mayar Sandbox API key, webhook token, and PKCS8_BASE64 private key
npm run dev
```

### 4. Configure Production Secrets & Deploy

```bash
npx wrangler secret put MAYAR_API_KEY
npx wrangler secret put ED25519_PRIVATE_KEY
npx wrangler secret put MAYAR_WEBHOOK_TOKEN
# Optional HMAC-SHA256 secret if using signed webhook headers:
# npx wrangler secret put MAYAR_WEBHOOK_SECRET

npm run deploy
```

### 5. Production address

`wrangler.toml` attaches the Worker to a hostname of its own (`routes` with `custom_domain = true`), because `*.workers.dev`
is DNS-blocked by at least one Indonesian carrier (XL). Released APKs call that hostname through the repository variable
`MONEV_DONATION_API_BASE`, and `workers_dev` stays enabled so the v0.1.0/v0.1.1 APKs and the Mayar webhook keep working.
A hostname is baked into every APK, so attach and verify a new one before tagging a release, never after.

---

## Mayar.id Integration Notes

1. **Environments (`MAYAR_API_BASE`, Headless API V2):**
   - Sandbox: `https://api.mayar.io/hl/v2`
   - Production: `https://api.mayar.id/hl/v2` (default)
   - V1 (`/hl/v1`) is deprecated by Mayar on 2026-10-01. Status reads (`/transactions/{id}`, `/payments/{id}`) always use `/hl/v2`, even if `MAYAR_API_BASE` still points to `/hl/v1`.
   - The body `statusCode` is treated as authoritative (some V2 endpoints return HTTP 200 with an error code).
2. **Payment Creation Path (`MAYAR_CREATE_PATH`):**
   - **`/payments/create` (Default, V2 native QRIS):** Sends `{ name, email, amount, mobile, description, expiredAt, paymentMethod: "qris", extraData: { transaction_id, user_hash, tier } }`. `redirectUrl` is intentionally omitted (Mayar V2 rejects it with `400` when the payment request cannot persist it). The QRIS string is read fail-closed from `data.paymentDetail.qr_code.channel_properties.qr_string`; `data.link` stays as the hosted fallback. The `qris` channel must be enabled in Mayar -> Payment Method Settings, otherwise create returns `400 Payment method "qris" is not available or disabled`.
   - **`/invoices/create` (V2):** Invoice with `items`, `redirectUrl`, `paymentMethod: "qris"`, and `extraData`.
   - **Legacy V1 `/invoice/create` / `/payment/create`:** Kept for compatibility (`redirectUrl` / `redirectURL` respectively; `/payment/create` also embeds `[tx:<uuid>]` in `description`).
   - **`/qr-codes/create` (V2) / `/qrcode/create` (V1):** Sends `{ amount }` and populates `qris_image_url` from `data.url` (and `qris_payload` from V2 `qrString`). Not recommended: Mayar returns no `transactionId` or `extraData`, so neither the webhook nor polling can match the payment.
3. **Settlement:** A QRIS string is a rendering concern, never evidence of payment. Webhook and status polling both call the single idempotent `fulfillPaidTransaction` only after Mayar's transaction detail reports `paid`.
4. **Webhook Registration & Verification:**
   - Register your Worker URL in **Mayar Dashboard -> Integration -> Webhook** (or `POST /hl/v2/webhooks/update`) as:
     `https://<your-worker>.workers.dev/api/webhook/mayar?token=<MAYAR_WEBHOOK_TOKEN>`
   - Because standard Mayar webhooks do not always attach an HMAC header out of the box, configuring `MAYAR_WEBHOOK_TOKEN` validates `?token=`, `Authorization: Bearer`, `x-mayar-token`, or `x-callback-token` using SHA-256 constant-time comparison.
   - If you also configure `MAYAR_WEBHOOK_SECRET` (e.g., via a signing proxy or custom header), the worker verifies `HMAC-SHA256(rawBody, secret)` from `x-mayar-signature` / `x-webhook-signature` / `x-signature` (accepting hex, `sha256=<hex>`, or base64).
   - If neither `MAYAR_WEBHOOK_TOKEN` nor `MAYAR_WEBHOOK_SECRET` is configured, the webhook endpoint fails closed with HTTP `500`.
