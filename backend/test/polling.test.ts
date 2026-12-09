import { describe, expect, it, vi } from "vitest";
import { bytesToBase64, verifyLicenseToken } from "../src/crypto/ed25519.js";
import { handleRequest } from "../src/router.js";
import { InMemoryKVStore } from "../src/storage/kv.js";
import type { Env, RuntimeDeps } from "../src/types.js";

const QR_STRING = "00020101021226670016COM.NOBUBANK.WWW0118936005030000089824MAYARQRISTEST6304ABCD";

async function createTestKeys() {
  const kp = (await crypto.subtle.generateKey({ name: "Ed25519" }, true, ["sign", "verify"])) as CryptoKeyPair;
  return {
    pkcs8Base64: bytesToBase64(new Uint8Array((await crypto.subtle.exportKey("pkcs8", kp.privateKey)) as ArrayBuffer)),
    rawBase64: bytesToBase64(new Uint8Array((await crypto.subtle.exportKey("raw", kp.publicKey)) as ArrayBuffer)),
  };
}

type TxDetail = { status: string; amount: unknown; extraData?: unknown } | "network_error" | "http_500";

/**
 * Fake Mayar V2: POST /payments/create returns a native QRIS instrument;
 * GET /transactions/{id} returns whatever `txDetail` currently holds.
 */
function createMayarV2Mock(initial: TxDetail) {
  const state = { txDetail: initial };
  const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
    const url = String(input);
    const method = init?.method ?? "GET";
    if (method === "POST" && url.endsWith("/hl/v2/payments/create")) {
      const body = JSON.parse(String(init?.body));
      return new Response(
        JSON.stringify({
          statusCode: 200,
          messages: "success",
          data: {
            id: "mayar-pay-1",
            transactionId: "mayar-tx-1",
            link: "https://testingmayar.myr.id/pl/abc",
            paymentDetail: {
              qr_code: { channel_properties: { qr_string: QR_STRING, expires_at: body.expiredAt } },
            },
          },
        }),
        { status: 200 },
      );
    }
    if (method === "GET" && url === "https://api.mayar.io/hl/v2/transactions/mayar-tx-1") {
      if (state.txDetail === "network_error") {
        throw new TypeError("fetch failed");
      }
      if (state.txDetail === "http_500") {
        return new Response(JSON.stringify({ statusCode: 500, messages: "Internal Error" }), { status: 500 });
      }
      return new Response(
        JSON.stringify({ statusCode: 200, messages: "success", data: { id: "mayar-tx-1", ...state.txDetail } }),
        { status: 200 },
      );
    }
    return new Response(JSON.stringify({ statusCode: 404, messages: "Not Found" }), { status: 404 });
  });
  const providerReads = () =>
    fetchMock.mock.calls.filter(([, init]) => (init?.method ?? "GET") === "GET").length;
  return { state, fetchMock, providerReads };
}

async function setup(initial: TxDetail) {
  const keys = await createTestKeys();
  const clock = { nowMs: Date.parse("2026-12-08T13:00:00.000Z") };
  const kv = new InMemoryKVStore(() => clock.nowMs);
  const mayar = createMayarV2Mock(initial);
  const env: Env = {
    MAYAR_API_BASE: "https://api.mayar.io/hl/v2",
    MAYAR_CREATE_PATH: "/payments/create",
    MAYAR_API_KEY: "sandbox-key",
    MAYAR_WEBHOOK_TOKEN: "wh-token",
    ED25519_PRIVATE_KEY: keys.pkcs8Base64,
  };
  const deps: RuntimeDeps = {
    kv,
    fetchImpl: mayar.fetchMock,
    now: () => clock.nowMs,
    uuid: () => "tx-poll-0001",
  };

  const createRes = await handleRequest(
    new Request("https://donate.test/api/donate/create", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ user_hash: "c".repeat(64), tier: "kopi_10k" }),
    }),
    env,
    deps,
  );
  expect(createRes.status).toBe(201);
  const created = (await createRes.json()) as Record<string, unknown>;

  const poll = async () => {
    const res = await handleRequest(new Request("https://donate.test/api/donate/status?tx=tx-poll-0001"), env, deps);
    expect(res.status).toBe(200);
    return (await res.json()) as Record<string, unknown>;
  };
  const webhook = async (body: unknown) =>
    handleRequest(
      new Request("https://donate.test/api/webhook/mayar?token=wh-token", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
      }),
      env,
      deps,
    );

  return { keys, clock, kv, mayar, env, deps, created, poll, webhook };
}

const paidWebhookBody = {
  event: "payment.received",
  data: { id: "mayar-pay-1", transactionId: "mayar-tx-1", status: "SUCCESS", amount: 10000 },
};

describe("Native QRIS create + active status polling fallback", () => {
  it("returns native qris_payload, polls created -> PENDING, then paid -> PAID with valid Ed25519 license", async () => {
    const t = await setup({ status: "created", amount: 10000, extraData: { transaction_id: "tx-poll-0001" } });
    expect(t.created).toMatchObject({
      transaction_id: "tx-poll-0001",
      mayar_id: "mayar-pay-1",
      mayar_transaction_id: "mayar-tx-1",
      status: "PENDING",
      qris_payload: QR_STRING,
      payment_url: "https://testingmayar.myr.id/pl/abc",
    });

    const pending = await t.poll();
    expect(pending.status).toBe("PENDING");
    expect(pending.license_token).toBeNull();
    expect(t.mayar.providerReads()).toBe(1);

    t.mayar.state.txDetail = { status: "paid", amount: 10000, extraData: { transaction_id: "tx-poll-0001" } };
    t.clock.nowMs += 5_000;
    const paid = await t.poll();
    expect(paid.status).toBe("PAID");
    expect(paid.unlocked_themes).toEqual(["pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob"]);
    expect(typeof paid.license_token).toBe("string");
    expect(t.mayar.providerReads()).toBe(2);

    const license = await verifyLicenseToken(String(paid.license_token), t.keys.rawBase64);
    expect(license).toEqual({
      user_hash: "c".repeat(64),
      tier: "kopi_10k",
      unlocked_themes: ["pixel_cat", "retro_bot", "cyber_shiba", "kawaii_blob"],
      issued_at: "2026-12-08T13:00:05.000Z",
    });

    // Once PAID, polls never call Mayar again and return the same token.
    t.clock.nowMs += 60_000;
    const again = await t.poll();
    expect(again.license_token).toBe(paid.license_token);
    expect(t.mayar.providerReads()).toBe(2);

    // Late webhook is idempotent (shared fulfillment) and returns the same token without a provider read.
    const late = await t.webhook(paidWebhookBody);
    expect(late.status).toBe(200);
    const lateJson = (await late.json()) as Record<string, unknown>;
    expect(lateJson.idempotent).toBe(true);
    expect(lateJson.license_token).toBe(paid.license_token);
    expect(t.mayar.providerReads()).toBe(2);
  });

  it("applies a 5-second KV cooldown (poll_check:<tx>, TTL 60s) between provider reads", async () => {
    const t = await setup({ status: "unpaid", amount: 10000 });
    await t.poll();
    expect(t.mayar.providerReads()).toBe(1);

    const cooldown = JSON.parse(String(await t.kv.get("poll_check:tx-poll-0001")));
    expect(cooldown).toEqual({ checked_at_ms: t.clock.nowMs });

    t.clock.nowMs += 4_999;
    expect((await t.poll()).status).toBe("PENDING");
    expect(t.mayar.providerReads()).toBe(1);

    t.clock.nowMs += 1;
    await t.poll();
    expect(t.mayar.providerReads()).toBe(2);

    // Cooldown entry expires via KV TTL (60s minimum).
    t.clock.nowMs += 60_000;
    expect(await t.kv.get("poll_check:tx-poll-0001")).toBeNull();
  });

  it("rejects underpaid or mismatched transactions and stays PENDING", async () => {
    const t = await setup({ status: "paid", amount: 9000 });
    const underpaid = await t.poll();
    expect(underpaid.status).toBe("PENDING");
    expect(underpaid.license_token).toBeNull();

    t.mayar.state.txDetail = { status: "paid", amount: 10000, extraData: { transaction_id: "someone-else" } };
    t.clock.nowMs += 5_000;
    const mismatched = await t.poll();
    expect(mismatched.status).toBe("PENDING");
    expect(mismatched.license_token).toBeNull();
    expect(t.mayar.providerReads()).toBe(2);
  });

  it("gracefully stays PENDING on network errors and 5xx, then recovers", async () => {
    const t = await setup("network_error");
    expect((await t.poll()).status).toBe("PENDING");

    t.mayar.state.txDetail = "http_500";
    t.clock.nowMs += 5_000;
    expect((await t.poll()).status).toBe("PENDING");

    t.mayar.state.txDetail = { status: "paid", amount: 10000 };
    t.clock.nowMs += 5_000;
    const paid = await t.poll();
    expect(paid.status).toBe("PAID");
    expect(typeof paid.license_token).toBe("string");
  });

  it("reports EXPIRED when Mayar reports closed/expired and stops polling the provider", async () => {
    const t = await setup({ status: "closed", amount: 10000 });
    const expired = await t.poll();
    expect(expired.status).toBe("EXPIRED");
    expect(expired.license_token).toBeNull();

    t.clock.nowMs += 10_000;
    expect((await t.poll()).status).toBe("EXPIRED");
    expect(t.mayar.providerReads()).toBe(1);
  });
});

describe("Webhook fail-closed verification against GET /transactions/{id}", () => {
  it("does not fulfill when Mayar reports pending (409) or is unreachable (503)", async () => {
    const t = await setup({ status: "unpaid", amount: 10000 });
    const pendingRes = await t.webhook(paidWebhookBody);
    expect(pendingRes.status).toBe(409);
    expect(((await pendingRes.json()) as Record<string, unknown>).error).toBe("payment_not_confirmed");

    t.mayar.state.txDetail = "network_error";
    const unreachable = await t.webhook(paidWebhookBody);
    expect(unreachable.status).toBe(503);

    t.clock.nowMs += 5_000;
    t.mayar.state.txDetail = { status: "unpaid", amount: 10000 };
    expect((await t.poll()).license_token).toBeNull();
  });

  it("rejects a webhook when Mayar reports an underpaid amount", async () => {
    const t = await setup({ status: "paid", amount: 5000 });
    const res = await t.webhook(paidWebhookBody);
    expect(res.status).toBe(400);
    expect(((await res.json()) as Record<string, unknown>).error).toBe("amount_mismatch");
  });

  it("fulfills once when Mayar confirms paid, and duplicate deliveries stay idempotent", async () => {
    const t = await setup({ status: "paid", amount: 10000, extraData: { transaction_id: "tx-poll-0001" } });
    const first = await t.webhook(paidWebhookBody);
    expect(first.status).toBe(200);
    const firstJson = (await first.json()) as Record<string, unknown>;
    expect(firstJson.status).toBe("PAID");
    expect(firstJson.idempotent).toBeUndefined();
    expect(await verifyLicenseToken(String(firstJson.license_token), t.keys.rawBase64)).not.toBeNull();

    const dup = await t.webhook(paidWebhookBody);
    const dupJson = (await dup.json()) as Record<string, unknown>;
    expect(dupJson.idempotent).toBe(true);
    expect(dupJson.license_token).toBe(firstJson.license_token);
    expect(t.mayar.providerReads()).toBe(1);

    const status = await t.poll();
    expect(status.status).toBe("PAID");
    expect(status.license_token).toBe(firstJson.license_token);
  });
});
