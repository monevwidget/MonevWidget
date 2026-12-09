import { describe, expect, it, vi } from "vitest";
import {
  DEFAULT_MAYAR_API_BASE,
  DEFAULT_MAYAR_CREATE_PATH,
  MayarApiError,
  checkMayarPaymentStatus,
  createMayarPayment,
  parseNativeQrisInstrument,
  resolveMayarV2Base,
} from "../src/mayar/client.js";
import { getTierDefinition } from "../src/tiers.js";
import type { Env, TransactionRecord } from "../src/types.js";

const QR_STRING =
  "00020101021226670016COM.NOBUBANK.WWW01189360050300000898240214545454545454540303UMI51440014ID.CO.QRIS.WWW0215ID20232921373240303UMI5204481253033605405250005802ID5910MAYAR TEST6007JAKARTA6304ABCD";

function jsonRes(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status });
}

const createInput = () => ({
  transactionId: "tx-v2-native-1",
  userHash: "a".repeat(64),
  tier: getTierDefinition("paket_25k")!,
  expiresAtIso: "2026-12-08T14:00:00.000Z",
});

describe("Mayar V2 /payments/create native QRIS", () => {
  it("defaults to https://api.mayar.id/hl/v2/payments/create with paymentMethod qris, extraData, and no redirectUrl", async () => {
    expect(DEFAULT_MAYAR_API_BASE).toBe("https://api.mayar.id/hl/v2");
    expect(DEFAULT_MAYAR_CREATE_PATH).toBe("/payments/create");

    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      jsonRes({
        statusCode: 200,
        messages: "success",
        data: {
          id: "pay-req-1",
          transactionId: "mayar-tx-1",
          link: "https://testingmayar.myr.id/pl/rqp9x2k7m3a",
          expiredAt: "2026-12-08T14:00:00.000Z",
          paymentDetail: {
            qr_code: {
              channel_properties: {
                qr_string: QR_STRING,
                expires_at: "2026-12-08T13:30:00.000Z",
              },
            },
          },
        },
      }),
    );

    const result = await createMayarPayment(createInput(), { MAYAR_API_KEY: "prod-key" }, fetchMock);

    const [url, init] = fetchMock.mock.calls[0]!;
    expect(url).toBe("https://api.mayar.id/hl/v2/payments/create");
    expect(init?.method).toBe("POST");
    expect((init?.headers as Record<string, string>).Authorization).toBe("Bearer prod-key");
    const sent = JSON.parse(String(init?.body));
    expect(sent).toMatchObject({
      amount: 25000,
      paymentMethod: "qris",
      expiredAt: "2026-12-08T14:00:00.000Z",
      extraData: { transaction_id: "tx-v2-native-1", user_hash: "a".repeat(64), tier: "paket_25k" },
    });
    expect(typeof sent.name).toBe("string");
    expect(typeof sent.email).toBe("string");
    expect(typeof sent.mobile).toBe("string");
    expect(typeof sent.description).toBe("string");
    expect(sent).not.toHaveProperty("redirectUrl");
    expect(sent).not.toHaveProperty("redirectURL");

    expect(result).toEqual({
      mayarId: "pay-req-1",
      mayarTransactionId: "mayar-tx-1",
      qrisPayload: QR_STRING,
      qrisImageUrl: null,
      paymentUrl: "https://testingmayar.myr.id/pl/rqp9x2k7m3a",
      // Earlier channel expiry wins over payment expiry.
      expiresAt: "2026-12-08T13:30:00.000Z",
    });
  });

  it("prefers data.expiredAt when it is earlier than the channel expiry", async () => {
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      jsonRes({
        statusCode: 200,
        data: {
          id: "p",
          transactionId: "t",
          link: "https://x.myr.id/pl/1",
          expiredAt: Date.parse("2026-12-08T13:10:00.000Z"),
          paymentDetail: {
            qr_code: {
              channel_properties: { qr_string: QR_STRING, expires_at: "2026-12-08T13:45:00.000Z" },
            },
          },
        },
      }),
    );
    const result = await createMayarPayment(createInput(), { MAYAR_API_KEY: "k" }, fetchMock);
    expect(result.expiresAt).toBe("2026-12-08T13:10:00.000Z");
  });

  it("falls back to hosted link (never throws) when paymentDetail is malformed", async () => {
    const malformedDetails: unknown[] = [
      "not-an-object",
      null,
      [],
      { qr_code: null },
      { qr_code: "x" },
      { qr_code: { channel_properties: [] } },
      { qr_code: { channel_properties: { qr_string: 12345 } } },
      { qr_code: { channel_properties: { qr_string: "   " } } },
      { va: { number: "123" } },
    ];

    for (const paymentDetail of malformedDetails) {
      expect(parseNativeQrisInstrument({ paymentDetail })).toBeNull();
      const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
        jsonRes({
          statusCode: 200,
          data: {
            id: "pay-req-2",
            transactionId: "mayar-tx-2",
            link: "https://testingmayar.myr.id/pl/fallback",
            expiredAt: "not-a-date",
            paymentDetail,
          },
        }),
      );
      const result = await createMayarPayment(createInput(), { MAYAR_API_KEY: "k" }, fetchMock);
      expect(result.qrisPayload).toBeNull();
      expect(result.paymentUrl).toBe("https://testingmayar.myr.id/pl/fallback");
      expect(result.expiresAt).toBe("2026-12-08T14:00:00.000Z");
    }

    expect(parseNativeQrisInstrument(undefined)).toBeNull();
    expect(parseNativeQrisInstrument("string")).toBeNull();
  });

  it("supports V2 /qr-codes/create and keeps redirectUrl on V2 /invoices/create", async () => {
    const qrFetch = vi.fn<typeof fetch>().mockResolvedValue(
      jsonRes({
        statusCode: 200,
        messages: "success",
        data: { url: "https://media.mayar.id/qr.png", amount: 25000, qrString: QR_STRING },
      }),
    );
    const qr = await createMayarPayment(
      createInput(),
      { MAYAR_API_KEY: "k", MAYAR_CREATE_PATH: "/qr-codes/create" },
      qrFetch,
    );
    expect(qrFetch.mock.calls[0]![0]).toBe("https://api.mayar.id/hl/v2/qr-codes/create");
    expect(JSON.parse(String(qrFetch.mock.calls[0]![1]?.body))).toEqual({ amount: 25000 });
    expect(qr.qrisImageUrl).toBe("https://media.mayar.id/qr.png");
    expect(qr.qrisPayload).toBe(QR_STRING);

    const invFetch = vi.fn<typeof fetch>().mockResolvedValue(
      jsonRes({ statusCode: 200, data: { id: "i", transactionId: "t", link: "https://x/inv" } }),
    );
    await createMayarPayment(
      createInput(),
      { MAYAR_API_KEY: "k", MAYAR_CREATE_PATH: "/invoices/create", MAYAR_REDIRECT_URL: "https://r.example" },
      invFetch,
    );
    const invBody = JSON.parse(String(invFetch.mock.calls[0]![1]?.body));
    expect(invBody.redirectUrl).toBe("https://r.example");
    expect(invBody.paymentMethod).toBe("qris");
    expect(invBody.items[0].rate).toBe(25000);
    expect(invBody.extraData.transaction_id).toBe("tx-v2-native-1");
  });

  it("treats body statusCode as authoritative and surfaces 429 duplicate-create", async () => {
    const http200Error = vi.fn<typeof fetch>().mockResolvedValue(
      jsonRes({ statusCode: 400, messages: "Payment method \"qris\" is not available or disabled" }, 200),
    );
    await expect(createMayarPayment(createInput(), { MAYAR_API_KEY: "k" }, http200Error)).rejects.toMatchObject({
      statusCode: 502,
      message: "Payment method \"qris\" is not available or disabled",
    });

    const dup = vi.fn<typeof fetch>().mockImplementation(async () =>
      jsonRes({ statusCode: 429, messages: "Duplicate request detected. Please wait 1 minute before trying again." }, 429),
    );
    await expect(createMayarPayment(createInput(), { MAYAR_API_KEY: "k" }, dup)).rejects.toBeInstanceOf(MayarApiError);
    await expect(createMayarPayment(createInput(), { MAYAR_API_KEY: "k" }, dup)).rejects.toMatchObject({
      statusCode: 429,
    });
  });
});

describe("checkMayarPaymentStatus", () => {
  const record: Pick<TransactionRecord, "transaction_id" | "amount" | "mayar_id" | "mayar_transaction_id"> = {
    transaction_id: "tx-local-abc",
    amount: 10000,
    mayar_id: "pay-req-9",
    mayar_transaction_id: "mayar-tx-9",
  };
  const env: Env = { MAYAR_API_KEY: "key-123" };

  it("calls GET /transactions/{id} on V2 and returns paid when status=paid and amount >= expected", async () => {
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      jsonRes({
        statusCode: 200,
        messages: "success",
        data: { id: "mayar-tx-9", status: "paid", amount: 10000, extraData: { transaction_id: "tx-local-abc" } },
      }),
    );
    const result = await checkMayarPaymentStatus(record, env, fetchMock);
    expect(result).toEqual({ state: "paid", amount: 10000 });
    const [url, init] = fetchMock.mock.calls[0]!;
    expect(url).toBe("https://api.mayar.id/hl/v2/transactions/mayar-tx-9");
    expect(init?.method).toBe("GET");
    expect((init?.headers as Record<string, string>).Authorization).toBe("Bearer key-123");

    const settled = vi.fn<typeof fetch>().mockResolvedValue(
      jsonRes({ statusCode: 200, data: { status: "SETTLED", amount: "15000", extraData: null } }),
    );
    expect(await checkMayarPaymentStatus(record, env, settled)).toEqual({ state: "paid", amount: 15000 });
  });

  it("falls back to GET /payments/{mayar_id}, maps V1 base to V2, and URL-encodes IDs", async () => {
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      jsonRes({ statusCode: 200, data: { id: "a/b", status: "unpaid", amount: 10000 } }),
    );
    const result = await checkMayarPaymentStatus(
      { ...record, mayar_transaction_id: null, mayar_id: "a/b" },
      { MAYAR_API_KEY: "k", MAYAR_API_BASE: "https://api.mayar.io/hl/v1/" },
      fetchMock,
    );
    expect(result).toEqual({ state: "pending", amount: 10000 });
    expect(fetchMock.mock.calls[0]![0]).toBe("https://api.mayar.io/hl/v2/payments/a%2Fb");
    expect(resolveMayarV2Base({ MAYAR_API_BASE: "https://api.mayar.io/hl/v2" })).toBe("https://api.mayar.io/hl/v2");
  });

  it("maps created/unpaid -> pending and closed/expired -> expired", async () => {
    for (const [status, state] of [
      ["created", "pending"],
      ["unpaid", "pending"],
      ["closed", "expired"],
      ["expired", "expired"],
    ] as const) {
      const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
        jsonRes({ statusCode: 200, data: { status, amount: 10000 } }),
      );
      expect((await checkMayarPaymentStatus(record, env, fetchMock)).state).toBe(state);
    }
  });

  it("rejects underpaid, mismatched extraData, unknown status, and never treats them as paid", async () => {
    const underpaid = vi.fn<typeof fetch>().mockResolvedValue(
      jsonRes({ statusCode: 200, data: { status: "paid", amount: 9999 } }),
    );
    expect(await checkMayarPaymentStatus(record, env, underpaid)).toEqual({
      state: "unavailable",
      amount: 9999,
      reason: "amount_mismatch",
    });

    const missingAmount = vi.fn<typeof fetch>().mockResolvedValue(
      jsonRes({ statusCode: 200, data: { status: "paid", amount: "1e5" } }),
    );
    expect((await checkMayarPaymentStatus(record, env, missingAmount)).reason).toBe("amount_mismatch");

    const mismatch = vi.fn<typeof fetch>().mockResolvedValue(
      jsonRes({ statusCode: 200, data: { status: "paid", amount: 10000, extraData: { transactionId: "other-tx" } } }),
    );
    expect(await checkMayarPaymentStatus(record, env, mismatch)).toEqual({
      state: "unavailable",
      amount: 10000,
      reason: "transaction_mismatch",
    });

    const unknown = vi.fn<typeof fetch>().mockResolvedValue(
      jsonRes({ statusCode: 200, data: { status: "success", amount: 10000 } }),
    );
    expect((await checkMayarPaymentStatus(record, env, unknown)).state).toBe("unavailable");
  });

  it("never throws on network errors, 5xx, body error codes, malformed JSON, or missing config", async () => {
    const network = vi.fn<typeof fetch>().mockRejectedValue(new TypeError("fetch failed"));
    expect(await checkMayarPaymentStatus(record, env, network)).toEqual({
      state: "unavailable",
      amount: null,
      reason: "network_error",
    });

    const server = vi.fn<typeof fetch>().mockResolvedValue(new Response("Bad Gateway", { status: 502 }));
    expect((await checkMayarPaymentStatus(record, env, server)).reason).toBe("http_error");

    const bodyError = vi.fn<typeof fetch>().mockResolvedValue(jsonRes({ statusCode: 404, messages: "Not Found" }, 200));
    expect((await checkMayarPaymentStatus(record, env, bodyError)).reason).toBe("http_error");

    const garbage = vi.fn<typeof fetch>().mockResolvedValue(new Response("{not json", { status: 200 }));
    expect((await checkMayarPaymentStatus(record, env, garbage)).reason).toBe("invalid_response");

    const noFetch = vi.fn<typeof fetch>();
    expect((await checkMayarPaymentStatus(record, {}, noFetch)).reason).toBe("not_configured");
    expect(
      (await checkMayarPaymentStatus({ ...record, mayar_id: null, mayar_transaction_id: null }, env, noFetch)).reason,
    ).toBe("missing_reference");
    expect(noFetch).not.toHaveBeenCalled();
  });
});
