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
│   ├── mayar/client.ts       # Mayar.id Headless API client
│   ├── mayar/webhook.ts      # Constant-time token / HMAC-SHA256 webhook verification
│   └── handlers/
│       ├── donateCreate.ts   # POST /api/donate/create
│       ├── mayarWebhook.ts   # POST /api/webhook/mayar
│       └── donateStatus.ts   # GET /api/donate/status?tx=<id>
└── test/
    ├── ed25519.test.ts       # Ed25519 formats, Android invariants, tamper rejection
    ├── kv.test.ts            # InMemoryKVStore TTL & CloudflareKVAdapter tests
    ├── mayar.test.ts         # Mayar client modes & webhook auth tests
    └── integration.test.ts   # Full create -> webhook -> status -> verify flow
```

---

## Donation Tiers & Unlocked Themes

| Tier ID | Amount (IDR) | Label | `unlocked_themes` |
|---|---:|---|---|
| `esteh_5k` | Rp5.000 | Es Teh Manis | `["pixel_cat"]` |
| `kopi_10k` | Rp10.000 | Kopi Susu | `["pixel_cat", "retro_bot"]` |
| `paket_25k` | Rp25.000 | Paket Traktir | `["pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob"]` |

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
- `tier`: `esteh_5k`, `kopi_10k`, or `paket_25k`.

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
  "qris_payload": null,
  "qris_image_url": null,
  "payment_url": "https://yourbrand.mayar.shop/invoices/...",
  "expires_at": "2026-12-08T14:20:00.000Z"
}
```

### 2. `POST /api/webhook/mayar`

Receives Mayar payment webhook events, verifies authenticity, validates paid amount (`>= expected`), marks the KV transaction `PAID`, and mints an Ed25519-signed license token.

- Duplicate `payment.received` deliveries are **idempotent** (returns the existing `license_token`).
- Non-fulfillment events (e.g., `payment.reminder`) return `200 OK` with `{ "ok": true, "ignored": true }`.
- Unauthenticated requests are rejected with `401` (and missing server webhook config fails closed with `500`).

### 3. `GET /api/donate/status?tx=<transaction_id>`

Polled by the Android app while the QRIS / payment modal is open.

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

---

## Mayar.id Integration Notes

1. **Environments (`MAYAR_API_BASE`):**
   - Sandbox: `https://api.mayar.io/hl/v1`
   - Production: `https://api.mayar.id/hl/v1`
2. **Payment Creation Path (`MAYAR_CREATE_PATH`):**
   - **`/invoice/create` (Default / Recommended):** Sends `items` + `extraData: { transaction_id, user_hash, tier }`, and returns Mayar's `id`, `transactionId`, and hosted `link` (where QRIS & local payment channels are presented). Indexed by both `transaction_id` and Mayar's `id`/`transactionId` so webhooks always match.
   - **`/payment/create`:** Sends a single payment request with `[tx:<uuid>]` embedded in `description`.
   - **`/qrcode/create`:** Calls Mayar's direct dynamic QR code endpoint (`{ amount }`) and populates `qris_image_url` from `data.url` (note: Mayar's v1 `/qrcode/create` response only returns `url` and `amount` without `transactionId`, so `/invoice/create` is strongly recommended unless using a gateway/proxy that returns QR metadata).
3. **Webhook Registration & Verification:**
   - Register your Worker URL in **Mayar Dashboard -> Integration -> Webhook** (or `POST /hl/v1/webhook/register`) as:
     `https://<your-worker>.workers.dev/api/webhook/mayar?token=<MAYAR_WEBHOOK_TOKEN>`
   - Because standard Mayar webhooks do not always attach an HMAC header out of the box, configuring `MAYAR_WEBHOOK_TOKEN` validates `?token=`, `Authorization: Bearer`, `x-mayar-token`, or `x-callback-token` using SHA-256 constant-time comparison.
   - If you also configure `MAYAR_WEBHOOK_SECRET` (e.g., via a signing proxy or custom header), the worker verifies `HMAC-SHA256(rawBody, secret)` from `x-mayar-signature` / `x-webhook-signature` / `x-signature` (accepting hex, `sha256=<hex>`, or base64).
   - If neither `MAYAR_WEBHOOK_TOKEN` nor `MAYAR_WEBHOOK_SECRET` is configured, the webhook endpoint fails closed with HTTP `500`.
