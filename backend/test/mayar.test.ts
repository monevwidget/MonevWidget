import { describe, expect, it, vi } from "vitest";
import { bytesToBase64, bytesToHex } from "../src/crypto/ed25519.js";
import { MayarApiError, createMayarPayment } from "../src/mayar/client.js";
import { parseMayarWebhookPayload, verifyMayarWebhookRequest } from "../src/mayar/webhook.js";
import { getTierDefinition } from "../src/tiers.js";
import type { Env } from "../src/types.js";

async function computeHmacSha256(secret: string, body: string): Promise<Uint8Array> {
  const key = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const sig = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(body));
  return new Uint8Array(sig);
}

describe("Mayar.id API client", () => {
  it("calls configurable MAYAR_API_BASE /invoice/create with Bearer MAYAR_API_KEY and extraData", async () => {
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify({
          statusCode: 200,
          messages: "success",
          data: {
            id: "inv-abc",
            transactionId: "mayar-tx-999",
            link: "https://sandbox.mayar.id/invoices/abc",
            expiredAt: 1796742000000,
          },
        }),
        { status: 200 },
      ),
    );

    const env: Env = {
      MAYAR_API_BASE: "https://api.mayar.io/hl/v1/",
      MAYAR_CREATE_PATH: "/invoice/create",
      MAYAR_API_KEY: "secret-sandbox-key",
      MAYAR_REDIRECT_URL: "https://example.org/done",
    };

    const tier = getTierDefinition("kopi_10k")!;
    const result = await createMayarPayment(
      {
        transactionId: "tx-local-1",
        userHash: "c".repeat(64),
        tier,
        expiresAtIso: "2026-12-08T14:00:00.000Z",
      },
      env,
      fetchMock,
    );

    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [url, init] = fetchMock.mock.calls[0]!;
    expect(url).toBe("https://api.mayar.io/hl/v1/invoice/create");
    expect(init?.method).toBe("POST");
    expect((init?.headers as Record<string, string>).Authorization).toBe("Bearer secret-sandbox-key");

    const sentBody = JSON.parse(String(init?.body));
    expect(sentBody.items[0].rate).toBe(10000);
    expect(sentBody.extraData).toEqual({
      transaction_id: "tx-local-1",
      user_hash: "c".repeat(64),
      tier: "kopi_10k",
    });

    expect(result).toEqual({
      mayarId: "inv-abc",
      mayarTransactionId: "mayar-tx-999",
      qrisPayload: null,
      qrisImageUrl: null,
      paymentUrl: "https://sandbox.mayar.id/invoices/abc",
      expiresAt: new Date(1796742000000).toISOString(),
    });
  });

  it("supports /qrcode/create endpoint mode returning QR image URL", async () => {
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify({
          statusCode: 200,
          messages: "Success",
          data: {
            url: "https://media.mayar.id/images/resized/480/qr-test.png",
            amount: 5000,
          },
        }),
        { status: 200 },
      ),
    );

    const env: Env = {
      MAYAR_API_BASE: "https://api.mayar.id/hl/v1",
      MAYAR_CREATE_PATH: "/qrcode/create",
      MAYAR_API_KEY: "prod-key",
    };

    const result = await createMayarPayment(
      {
        transactionId: "tx-qr-1",
        userHash: "d".repeat(64),
        tier: getTierDefinition("esteh_5k")!,
        expiresAtIso: "2026-12-08T14:00:00.000Z",
      },
      env,
      fetchMock,
    );

    expect(fetchMock.mock.calls[0]![0]).toBe("https://api.mayar.id/hl/v1/qrcode/create");
    expect(JSON.parse(String(fetchMock.mock.calls[0]![1]?.body))).toEqual({ amount: 5000 });
    expect(result.qrisImageUrl).toBe("https://media.mayar.id/images/resized/480/qr-test.png");
  });

  it("rejects missing MAYAR_API_KEY and wraps upstream errors cleanly", async () => {
    await expect(
      createMayarPayment(
        {
          transactionId: "tx-1",
          userHash: "e".repeat(64),
          tier: getTierDefinition("esteh_5k")!,
          expiresAtIso: "2026-12-08T14:00:00.000Z",
        },
        {},
      ),
    ).rejects.toThrow(MayarApiError);

    const failFetch = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(JSON.stringify({ statusCode: 401, messages: "Invalid token" }), { status: 401 }),
    );
    await expect(
      createMayarPayment(
        {
          transactionId: "tx-1",
          userHash: "e".repeat(64),
          tier: getTierDefinition("esteh_5k")!,
          expiresAtIso: "2026-12-08T14:00:00.000Z",
        },
        { MAYAR_API_KEY: "bad-key" },
        failFetch,
      ),
    ).rejects.toMatchObject({ statusCode: 502, message: "Invalid token" });
  });
});

describe("Mayar webhook verification & parsing", () => {
  const sampleBody = JSON.stringify({
    event: "payment.received",
    data: {
      id: "inv-1",
      transactionId: "tx-mayar-1",
      status: true,
      amount: 25000,
      extraData: {
        transaction_id: "local-tx-uuid",
      },
    },
  });

  it("fails closed if neither token nor HMAC secret is configured", async () => {
    const req = new Request("https://worker.test/api/webhook/mayar", {
      method: "POST",
      body: sampleBody,
    });
    const res = await verifyMayarWebhookRequest(req, sampleBody, {});
    expect(res.ok).toBe(false);
    expect(res.status).toBe(500);
  });

  it("verifies MAYAR_WEBHOOK_TOKEN via header, Bearer auth, or query parameter", async () => {
    const env: Env = { MAYAR_WEBHOOK_TOKEN: "super-webhook-token" };

    const viaHeader = new Request("https://worker.test/api/webhook/mayar", {
      method: "POST",
      headers: { "x-mayar-token": "super-webhook-token" },
      body: sampleBody,
    });
    expect((await verifyMayarWebhookRequest(viaHeader, sampleBody, env)).ok).toBe(true);

    const viaQuery = new Request("https://worker.test/api/webhook/mayar?token=super-webhook-token", {
      method: "POST",
      body: sampleBody,
    });
    expect((await verifyMayarWebhookRequest(viaQuery, sampleBody, env)).ok).toBe(true);

    const wrongToken = new Request("https://worker.test/api/webhook/mayar", {
      method: "POST",
      headers: { Authorization: "Bearer wrong-token" },
      body: sampleBody,
    });
    const failed = await verifyMayarWebhookRequest(wrongToken, sampleBody, env);
    expect(failed.ok).toBe(false);
    expect(failed.status).toBe(401);
  });

  it("verifies HMAC-SHA256 signatures in hex, sha256=hex, and base64 formats", async () => {
    const secret = "hmac-signing-secret";
    const env: Env = { MAYAR_WEBHOOK_SECRET: secret };
    const mac = await computeHmacSha256(secret, sampleBody);

    for (const sig of [
      bytesToHex(mac),
      `sha256=${bytesToHex(mac)}`,
      bytesToBase64(mac),
    ]) {
      const req = new Request("https://worker.test/api/webhook/mayar", {
        method: "POST",
        headers: { "x-mayar-signature": sig },
        body: sampleBody,
      });
      expect((await verifyMayarWebhookRequest(req, sampleBody, env)).ok).toBe(true);
    }

    const tamperedReq = new Request("https://worker.test/api/webhook/mayar", {
      method: "POST",
      headers: { "x-mayar-signature": bytesToHex(mac) },
      body: sampleBody.replace("25000", "100"),
    });
    const invalid = await verifyMayarWebhookRequest(
      tamperedReq,
      sampleBody.replace("25000", "100"),
      env,
    );
    expect(invalid.ok).toBe(false);
    expect(invalid.status).toBe(401);
  });

  it("parses payment.received vs payment.reminder events cleanly", () => {
    const paid = parseMayarWebhookPayload(sampleBody);
    expect(paid).toEqual({
      event: "payment.received",
      ignored: false,
      isPaid: true,
      directTransactionId: "local-tx-uuid",
      mayarRefs: ["tx-mayar-1", "inv-1"],
      amount: 25000,
    });

    const reminder = parseMayarWebhookPayload(
      JSON.stringify({ event: "payment.reminder", data: { id: "inv-1" } }),
    );
    expect(reminder.ignored).toBe(true);
    expect(reminder.isPaid).toBe(false);
  });

  it("enforces both token and HMAC signature in dual-auth mode", async () => {
    const secret = "dual-hmac-secret";
    const token = "dual-webhook-token";
    const env: Env = {
      MAYAR_WEBHOOK_TOKEN: token,
      MAYAR_WEBHOOK_SECRET: secret,
    };
    const macHex = bytesToHex(await computeHmacSha256(secret, sampleBody));

    const bothValid = new Request("https://worker.test/api/webhook/mayar", {
      method: "POST",
      headers: {
        "x-mayar-token": token,
        "x-mayar-signature": macHex,
      },
      body: sampleBody,
    });
    expect((await verifyMayarWebhookRequest(bothValid, sampleBody, env)).ok).toBe(true);

    const missingHmac = new Request("https://worker.test/api/webhook/mayar", {
      method: "POST",
      headers: { "x-mayar-token": token },
      body: sampleBody,
    });
    expect((await verifyMayarWebhookRequest(missingHmac, sampleBody, env)).status).toBe(401);

    const missingToken = new Request("https://worker.test/api/webhook/mayar", {
      method: "POST",
      headers: { "x-mayar-signature": macHex },
      body: sampleBody,
    });
    expect((await verifyMayarWebhookRequest(missingToken, sampleBody, env)).status).toBe(401);

    const wrongHmac = new Request("https://worker.test/api/webhook/mayar", {
      method: "POST",
      headers: {
        "x-mayar-token": token,
        "x-mayar-signature": "0".repeat(64),
      },
      body: sampleBody,
    });
    expect((await verifyMayarWebhookRequest(wrongHmac, sampleBody, env)).status).toBe(401);
  });

  it("supports /payment/create [tx:...] tagging and strict amount parsing", async () => {
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify({
          statusCode: 200,
          data: {
            id: "pay-1",
            transactionId: "pay-tx-1",
            link: "https://sandbox.mayar.id/pay/1",
          },
        }),
        { status: 200 },
      ),
    );

    const env: Env = {
      MAYAR_API_BASE: "https://api.mayar.io/hl/v1",
      MAYAR_CREATE_PATH: "/payment/create",
      MAYAR_API_KEY: "sandbox-key",
    };

    const result = await createMayarPayment(
      {
        transactionId: "tx-payment-tag-01",
        userHash: "a".repeat(64),
        tier: getTierDefinition("esteh_5k")!,
        expiresAtIso: "2026-12-08T14:00:00.000Z",
      },
      env,
      fetchMock,
    );

    expect(fetchMock.mock.calls[0]![0]).toBe("https://api.mayar.io/hl/v1/payment/create");
    const sent = JSON.parse(String(fetchMock.mock.calls[0]![1]?.body));
    expect(sent.redirectURL).toBeDefined();
    expect(sent.redirectUrl).toBeUndefined();
    expect(sent.paymentMethod).toBe("qris");
    expect(sent.extraData).toEqual({
      transaction_id: "tx-payment-tag-01",
      user_hash: "a".repeat(64),
      tier: "esteh_5k",
    });
    expect(sent.description).toContain("[tx:tx-payment-tag-01]");
    expect(result.paymentUrl).toBe("https://sandbox.mayar.id/pay/1");

    const parsedTag = parseMayarWebhookPayload(
      JSON.stringify({
        event: "payment.received",
        data: {
          status: "paid",
          amount: "5000.00",
          description: sent.description,
        },
      }),
    );
    expect(parsedTag.directTransactionId).toBe("tx-payment-tag-01");
    expect(parsedTag.amount).toBe(5000);

    for (const invalidAmount of [undefined, null, "", "abc", -100, "1e3", "0x10"]) {
      const parsedInvalid = parseMayarWebhookPayload(
        JSON.stringify({
          event: "payment.received",
          data: {
            status: "paid",
            amount: invalidAmount,
            extraData: { transaction_id: "tx-1" },
          },
        }),
      );
      expect(parsedInvalid.amount).toBeNull();
    }
  });
});
