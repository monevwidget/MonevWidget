import { describe, expect, it, vi } from "vitest";
import { bytesToBase64, verifyLicenseToken } from "../src/crypto/ed25519.js";
import { handleRequest } from "../src/router.js";
import { InMemoryKVStore } from "../src/storage/kv.js";
import type { Env, RuntimeDeps } from "../src/types.js";

async function createTestKeys() {
  const kp = (await crypto.subtle.generateKey(
    { name: "Ed25519" },
    true,
    ["sign", "verify"],
  )) as CryptoKeyPair;
  const pkcs8Base64 = bytesToBase64(
    new Uint8Array((await crypto.subtle.exportKey("pkcs8", kp.privateKey)) as ArrayBuffer),
  );
  const spkiBase64 = bytesToBase64(
    new Uint8Array((await crypto.subtle.exportKey("spki", kp.publicKey)) as ArrayBuffer),
  );
  const rawBase64 = bytesToBase64(
    new Uint8Array((await crypto.subtle.exportKey("raw", kp.publicKey)) as ArrayBuffer),
  );
  return { pkcs8Base64, spkiBase64, rawBase64 };
}

describe("Donation Worker end-to-end integration", () => {
  it("completes create -> pending status -> webhook PAID -> status with verifiable Ed25519 license", async () => {
    const keys = await createTestKeys();
    let nowMs = Date.parse("2026-12-08T13:00:00.000Z");
    const kv = new InMemoryKVStore(() => nowMs);
    let seq = 0;

    const txDetail = { status: "unpaid", amount: 25000 };
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      if ((init?.method ?? "GET") === "GET") {
        expect(String(input)).toBe("https://api.mayar.io/hl/v2/transactions/mayar-tx-100");
        return new Response(
          JSON.stringify({ statusCode: 200, messages: "success", data: { id: "mayar-tx-100", ...txDetail } }),
          { status: 200 },
        );
      }
      expect(String(input)).toBe("https://api.mayar.io/hl/v2/payments/create");
      return new Response(
        JSON.stringify({
          statusCode: 200,
          messages: "success",
          data: {
            id: "mayar-inv-100",
            transactionId: "mayar-tx-100",
            link: "https://sandbox.mayar.id/invoices/test100",
            qrisPayload: "00020101021226610014COM.MAYAR.WWW...",
            qrisImageUrl: "https://media.mayar.id/qr/test100.png",
            expiredAt: nowMs + 3600 * 1000,
          },
        }),
        { status: 200 },
      );
    });

    const env: Env = {
      MAYAR_API_BASE: "https://api.mayar.io/hl/v2",
      MAYAR_API_KEY: "test-mayar-key",
      MAYAR_WEBHOOK_TOKEN: "test-webhook-secret",
      ED25519_PRIVATE_KEY: keys.pkcs8Base64,
    };

    const deps: RuntimeDeps = {
      kv,
      fetchImpl: fetchMock,
      now: () => nowMs,
      uuid: () => `tx-uuid-${++seq}`,
    };

    // 1. Create donation (uppercase hex SHA-256 user_hash -> normalized lowercase)
    const userHashUpper = "A1B2C3D4".repeat(8);
    const userHashLower = userHashUpper.toLowerCase();

    const createRes = await handleRequest(
      new Request("https://donate.monevwidget.workers.dev/api/donate/create", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ user_hash: userHashUpper, tier: "paket_25k" }),
      }),
      env,
      deps,
    );

    expect(createRes.status).toBe(201);
    const created = (await createRes.json()) as Record<string, unknown>;
    expect(created).toMatchObject({
      transaction_id: "tx-uuid-1",
      mayar_id: "mayar-inv-100",
      mayar_transaction_id: "mayar-tx-100",
      tier: "paket_25k",
      amount: 25000,
      currency: "IDR",
      status: "PENDING",
      qris_payload: "00020101021226610014COM.MAYAR.WWW...",
      qris_image_url: "https://media.mayar.id/qr/test100.png",
      payment_url: "https://sandbox.mayar.id/invoices/test100",
    });

    // 2. Poll status while PENDING -> no license token yet
    const pendingStatusRes = await handleRequest(
      new Request("https://donate.monevwidget.workers.dev/api/donate/status?tx=tx-uuid-1"),
      env,
      deps,
    );
    expect(pendingStatusRes.status).toBe(200);
    const pendingBody = (await pendingStatusRes.json()) as Record<string, unknown>;
    expect(pendingBody.status).toBe("PENDING");
    expect(pendingBody.license_token).toBeNull();
    expect(pendingBody.unlocked_themes).toBeNull();

    // 3. Deliver Mayar webhook (simulate matching via Mayar's transactionId ONLY, without extraData).
    //    The worker confirms GET /transactions/{id} reports paid before fulfilling.
    nowMs += 45_000;
    txDetail.status = "paid";
    const webhookRes = await handleRequest(
      new Request("https://donate.monevwidget.workers.dev/api/webhook/mayar?token=test-webhook-secret", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          event: "payment.received",
          data: {
            id: "mayar-inv-100",
            transactionId: "mayar-tx-100",
            status: "paid",
            amount: 25000,
          },
        }),
      }),
      env,
      deps,
    );
    expect(webhookRes.status).toBe(200);
    const webhookBody = (await webhookRes.json()) as Record<string, unknown>;
    expect(webhookBody.ok).toBe(true);
    expect(webhookBody.status).toBe("PAID");
    expect(typeof webhookBody.license_token).toBe("string");

    // 4. Duplicate webhook delivery is idempotent and returns same token
    nowMs += 10_000;
    const dupWebhookRes = await handleRequest(
      new Request("https://donate.monevwidget.workers.dev/api/webhook/mayar", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "x-mayar-token": "test-webhook-secret",
        },
        body: JSON.stringify({
          event: "payment.received",
          data: {
            transactionId: "mayar-tx-100",
            status: true,
            amount: 25000,
          },
        }),
      }),
      env,
      deps,
    );
    expect(dupWebhookRes.status).toBe(200);
    const dupBody = (await dupWebhookRes.json()) as Record<string, unknown>;
    expect(dupBody.idempotent).toBe(true);
    expect(dupBody.license_token).toBe(webhookBody.license_token);

    // 5. Poll status after PAID -> returns signed license token
    const paidStatusRes = await handleRequest(
      new Request("https://donate.monevwidget.workers.dev/api/donate/status?tx=tx-uuid-1"),
      env,
      deps,
    );
    expect(paidStatusRes.status).toBe(200);
    const paidBody = (await paidStatusRes.json()) as Record<string, unknown>;
    expect(paidBody.status).toBe("PAID");
    expect(paidBody.license_token).toBe(webhookBody.license_token);
    expect(paidBody.unlocked_themes).toEqual([
      "pixel_cat",
      "retro_bot",
      "cyber_shiba",
      "kawaii_blob",
    ]);

    // 6. Verify Ed25519 signature with both SPKI and raw 32-byte public keys
    const verifiedSpki = await verifyLicenseToken(
      String(paidBody.license_token),
      keys.spkiBase64,
    );
    const verifiedRaw = await verifyLicenseToken(
      String(paidBody.license_token),
      keys.rawBase64,
    );

    const expectedLicense = {
      user_hash: userHashLower,
      tier: "paket_25k",
      unlocked_themes: ["pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob"],
      issued_at: "2026-12-08T13:00:45.000Z",
    };
    expect(verifiedSpki).toEqual(expectedLicense);
    expect(verifiedRaw).toEqual(expectedLicense);
  });

  it("supports all 3 donation tiers (Rp5000, Rp10000, Rp25000) and reports EXPIRED when past deadline", async () => {
    const keys = await createTestKeys();
    let nowMs = Date.parse("2026-12-08T10:00:00.000Z");
    const kv = new InMemoryKVStore(() => nowMs);
    let seq = 0;

    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (_url, init) => {
      const payload = JSON.parse(String(init?.body));
      const idx = seq;
      return new Response(
        JSON.stringify({
          statusCode: 200,
          data: {
            id: `inv-${idx}`,
            transactionId: `mtx-${idx}`,
            link: `https://mayar.id/pay/${idx}`,
            expiredAt: payload.expiredAt,
          },
        }),
        { status: 200 },
      );
    });

    const env: Env = {
      MAYAR_API_BASE: "https://api.mayar.io/hl/v2",
      MAYAR_API_KEY: "test-key",
      MAYAR_WEBHOOK_TOKEN: "wh-token",
      ED25519_PRIVATE_KEY: keys.pkcs8Base64,
      PAYMENT_TTL_SECONDS: "600",
    };
    const deps: RuntimeDeps = {
      kv,
      fetchImpl: fetchMock,
      now: () => nowMs,
      uuid: () => `tx-tier-${++seq}`,
    };

    const expectedTiers = [
      { tier: "esteh_5k", amount: 5000 },
      { tier: "kopi_10k", amount: 10000 },
      { tier: "paket_25k", amount: 25000 },
    ] as const;

    for (const expected of expectedTiers) {
      const res = await handleRequest(
        new Request("https://donate.test/api/donate/create", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ user_hash: "f".repeat(64), tier: expected.tier }),
        }),
        env,
        deps,
      );
      expect(res.status).toBe(201);
      const json = (await res.json()) as Record<string, unknown>;
      expect(json.amount).toBe(expected.amount);
      expect(json.tier).toBe(expected.tier);
    }

    // Advance past PAYMENT_TTL_SECONDS (600s) -> status becomes EXPIRED
    nowMs += 601_000;
    const expiredRes = await handleRequest(
      new Request("https://donate.test/api/donate/status?tx=tx-tier-1"),
      env,
      deps,
    );
    expect(expiredRes.status).toBe(200);
    const expiredJson = (await expiredRes.json()) as Record<string, unknown>;
    expect(expiredJson.status).toBe("EXPIRED");
    expect(expiredJson.license_token).toBeNull();
  });

  it("enforces validation, auth, underpayment rejection, and HTTP methods", async () => {
    const keys = await createTestKeys();
    const kv = new InMemoryKVStore();
    const env: Env = {
      MAYAR_API_KEY: "k",
      MAYAR_WEBHOOK_TOKEN: "secret-tok",
      ED25519_PRIVATE_KEY: keys.pkcs8Base64,
    };

    // Healthcheck
    const healthRes = await handleRequest(new Request("https://donate.test/health"), env, { kv });
    expect(healthRes.status).toBe(200);

    // Invalid tier & user_hash
    const badTier = await handleRequest(
      new Request("https://donate.test/api/donate/create", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ user_hash: "a".repeat(64), tier: "gratis_0" }),
      }),
      env,
      { kv },
    );
    expect(badTier.status).toBe(400);

    const badUser = await handleRequest(
      new Request("https://donate.test/api/donate/create", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ user_hash: "short", tier: "esteh_5k" }),
      }),
      env,
      { kv },
    );
    expect(badUser.status).toBe(400);

    // Method not allowed & missing tx
    const wrongMethod = await handleRequest(
      new Request("https://donate.test/api/donate/create", { method: "GET" }),
      env,
      { kv },
    );
    expect(wrongMethod.status).toBe(405);

    const missingTx = await handleRequest(
      new Request("https://donate.test/api/donate/status"),
      env,
      { kv },
    );
    expect(missingTx.status).toBe(400);

    const unknownTx = await handleRequest(
      new Request("https://donate.test/api/donate/status?tx=does-not-exist-123"),
      env,
      { kv },
    );
    expect(unknownTx.status).toBe(404);

    // Seed pending tx and verify underpayment rejection
    await kv.put(
      "tx:tx-underpay-1",
      JSON.stringify({
        transaction_id: "tx-underpay-1",
        user_hash: "a".repeat(64),
        tier: "paket_25k",
        amount: 25000,
        currency: "IDR",
        status: "PENDING",
        mayar_id: null,
        mayar_transaction_id: null,
        qris_payload: null,
        qris_image_url: null,
        payment_url: "https://mayar.id/x",
        created_at: "2026-12-08T00:00:00.000Z",
        expires_at: "2026-12-09T00:00:00.000Z",
        paid_at: null,
        unlocked_themes: null,
        license_token: null,
      }),
    );

    const underpayRes = await handleRequest(
      new Request("https://donate.test/api/webhook/mayar?token=secret-tok", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          event: "payment.received",
          data: {
            status: "paid",
            amount: 5000,
            extraData: { transaction_id: "tx-underpay-1" },
          },
        }),
      }),
      env,
      { kv },
    );
    expect(underpayRes.status).toBe(400);
    expect((await underpayRes.json() as Record<string, unknown>).error).toBe("amount_mismatch");

    // Missing / null / non-numeric / string-underpaid amounts must fail closed
    for (const badAmount of [undefined, null, "4999", "not-a-number"]) {
      const badAmountRes = await handleRequest(
        new Request("https://donate.test/api/webhook/mayar?token=secret-tok", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            event: "payment.received",
            data: {
              status: "paid",
              ...(badAmount !== undefined ? { amount: badAmount } : {}),
              extraData: { transaction_id: "tx-underpay-1" },
            },
          }),
        }),
        env,
        { kv },
      );
      expect(badAmountRes.status).toBe(400);
      expect((await badAmountRes.json() as Record<string, unknown>).error).toBe("amount_mismatch");
    }

    // String-encoded valid amount succeeds
    const validStringAmountRes = await handleRequest(
      new Request("https://donate.test/api/webhook/mayar?token=secret-tok", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          event: "payment.received",
          data: {
            status: "paid",
            amount: "25000",
            extraData: { transaction_id: "tx-underpay-1" },
          },
        }),
      }),
      env,
      { kv },
    );
    expect(validStringAmountRes.status).toBe(200);
    expect((await validStringAmountRes.json() as Record<string, unknown>).status).toBe("PAID");
  });

  it("keeps mayar_ref lookup indices durable past 24h after PAID and supports /payment/create + dual-auth", async () => {
    const keys = await createTestKeys();
    let nowMs = Date.parse("2026-12-08T10:00:00.000Z");
    const kv = new InMemoryKVStore(() => nowMs);
    let seq = 0;

    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      if ((init?.method ?? "GET") === "GET") {
        // Status reads always go to Headless API V2, even when MAYAR_API_BASE is legacy /hl/v1.
        expect(String(input)).toBe("https://api.mayar.io/hl/v2/transactions/mayar-pay-tx-77");
        return new Response(
          JSON.stringify({ statusCode: 200, data: { id: "mayar-pay-tx-77", status: "paid", amount: 5000 } }),
          { status: 200 },
        );
      }
      return new Response(
        JSON.stringify({
          statusCode: 200,
          data: {
            id: "mayar-pay-id-77",
            transactionId: "mayar-pay-tx-77",
            link: "https://sandbox.mayar.id/pay/77",
          },
        }),
        { status: 200 },
      );
    });

    const webhookSecret = "dual-hmac-secret";
    const webhookToken = "dual-token";
    const env: Env = {
      MAYAR_API_BASE: "https://api.mayar.io/hl/v1",
      MAYAR_CREATE_PATH: "/payment/create",
      MAYAR_API_KEY: "test-key",
      MAYAR_WEBHOOK_TOKEN: webhookToken,
      MAYAR_WEBHOOK_SECRET: webhookSecret,
      ED25519_PRIVATE_KEY: keys.pkcs8Base64,
    };
    const deps: RuntimeDeps = {
      kv,
      fetchImpl: fetchMock,
      now: () => nowMs,
      uuid: () => `tx-durable-${++seq}`,
    };

    const createRes = await handleRequest(
      new Request("https://donate.test/api/donate/create", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ user_hash: "b".repeat(64), tier: "esteh_5k" }),
      }),
      env,
      deps,
    );
    expect(createRes.status).toBe(201);

    const signBody = async (body: string) => {
      const hmacKey = await crypto.subtle.importKey(
        "raw",
        new TextEncoder().encode(webhookSecret),
        { name: "HMAC", hash: "SHA-256" },
        false,
        ["sign"],
      );
      const mac = new Uint8Array(
        await crypto.subtle.sign("HMAC", hmacKey, new TextEncoder().encode(body)),
      );
      return Array.from(mac)
        .map((b) => b.toString(16).padStart(2, "0"))
        .join("");
    };

    // Match solely via [tx:...] tag in description, requiring BOTH token and HMAC
    const firstBody = JSON.stringify({
      event: "payment.received",
      data: {
        status: "paid",
        amount: 5000,
        description: "MonevWidget Supporter Tier [tx:tx-durable-1]",
      },
    });
    const firstRes = await handleRequest(
      new Request("https://donate.test/api/webhook/mayar", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "x-mayar-token": webhookToken,
          "x-mayar-signature": await signBody(firstBody),
        },
        body: firstBody,
      }),
      env,
      deps,
    );
    expect(firstRes.status).toBe(200);
    const firstJson = (await firstRes.json()) as Record<string, unknown>;
    expect(firstJson.status).toBe("PAID");

    // Advance clock 25 hours (> 86400s initial TTL); retry matching ONLY via mayar transactionId
    nowMs += 90_000 * 1000;
    const retryBody = JSON.stringify({
      event: "payment.received",
      data: {
        transactionId: "mayar-pay-tx-77",
        status: "paid",
        amount: 5000,
      },
    });
    const retryRes = await handleRequest(
      new Request("https://donate.test/api/webhook/mayar", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "x-mayar-token": webhookToken,
          "x-mayar-signature": await signBody(retryBody),
        },
        body: retryBody,
      }),
      env,
      deps,
    );
    expect(retryRes.status).toBe(200);
    const retryJson = (await retryRes.json()) as Record<string, unknown>;
    expect(retryJson.idempotent).toBe(true);
    expect(retryJson.license_token).toBe(firstJson.license_token);
  });
});
