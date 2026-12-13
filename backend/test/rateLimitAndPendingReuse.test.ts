import { describe, expect, it, vi } from "vitest";
import { handleRequest } from "../src/router.js";
import { InMemoryKVStore } from "../src/storage/kv.js";
import { createTestBuddyDb } from "./helpers/sqliteD1.js";
import type { RateLimiter, RuntimeDeps } from "../src/types.js";

/** Counts per key like the real binding does; `broken` makes it throw. */
class FakeLimiter implements RateLimiter {
  readonly hits: string[] = [];
  private readonly counts = new Map<string, number>();

  constructor(
    private readonly capacity: number,
    private readonly broken = false,
  ) {}

  async limit(options: { key: string }): Promise<{ success: boolean }> {
    if (this.broken) {
      throw new Error("binding down");
    }
    this.hits.push(options.key);
    const next = (this.counts.get(options.key) ?? 0) + 1;
    this.counts.set(options.key, next);
    return { success: next <= this.capacity };
  }
}

function setup(
  limiters: { ip?: RateLimiter; global?: RateLimiter } = {},
  extraEnv: Record<string, string> = {},
) {
  let nowMs = Date.parse("2026-12-12T08:00:00.000Z");
  let txSeq = 0;
  let mayarSeq = 0;
  const kv = new InMemoryKVStore(() => nowMs);
  const buddyDb = createTestBuddyDb();
  const mayarCreate = vi.fn(async () => {
    mayarSeq += 1;
    return new Response(
      JSON.stringify({
        statusCode: 200,
        messages: "success",
        data: {
          id: `mayar-inv-${mayarSeq}`,
          transactionId: `mayar-tx-${mayarSeq}`,
          link: `https://sandbox.mayar.id/invoices/${mayarSeq}`,
          qrisPayload: "00020101021226610014COM.MAYAR.WWW...",
          qrisImageUrl: `https://media.mayar.id/qr/${mayarSeq}.png`,
          expiredAt: nowMs + 3600 * 1000,
        },
      }),
      { status: 200, headers: { "Content-Type": "application/json" } },
    );
  });
  const env = { MAYAR_API_BASE: "https://api.mayar.io/hl/v2", MAYAR_API_KEY: "test-mayar-key", ...extraEnv };
  const deps: RuntimeDeps = {
    kv,
    buddyDb,
    fetchImpl: mayarCreate as unknown as typeof fetch,
    now: () => nowMs,
    uuid: () => `tx-${++txSeq}`,
    ipRateLimiter: limiters.ip,
    globalRateLimiter: limiters.global,
  };
  const post = (path: string, body: unknown, ip = "203.0.113.7") =>
    handleRequest(
      new Request(`https://donate.test${path}`, {
        method: "POST",
        headers: { "Content-Type": "application/json", "CF-Connecting-IP": ip },
        body: JSON.stringify(body),
      }),
      env,
      deps,
    );
  const create = (userHash: string, tier = "kopi_10k", ip?: string) =>
    post("/api/donate/create", { user_hash: userHash, tier }, ip);
  const advance = (ms: number) => {
    nowMs += ms;
  };
  return { create, post, mayarCreate, kv, advance };
}

const HASH_A = "a".repeat(64);
const HASH_B = "b".repeat(64);

describe("POST /api/donate/create: pending reuse", () => {
  it("hands back the live PENDING transaction instead of a second Mayar payment", async () => {
    const { create, mayarCreate } = setup();
    const first = await create(HASH_A);
    expect(first.status).toBe(201);
    const firstBody = (await first.json()) as Record<string, unknown>;
    expect(firstBody.reused).toBe(false);

    const second = await create(HASH_A);
    expect(second.status).toBe(200);
    const secondBody = (await second.json()) as Record<string, unknown>;
    expect(secondBody.reused).toBe(true);
    expect(secondBody.transaction_id).toBe(firstBody.transaction_id);
    expect(secondBody.qris_payload).toBe(firstBody.qris_payload);
    expect(secondBody.expires_at).toBe(firstBody.expires_at);
    expect(mayarCreate).toHaveBeenCalledTimes(1);
  });

  it("normalizes the hash before looking the pointer up", async () => {
    const { create, mayarCreate } = setup();
    await create("A".repeat(64));
    const again = await create(HASH_A);
    expect(again.status).toBe(200);
    expect(mayarCreate).toHaveBeenCalledTimes(1);
  });

  it("still creates a new invoice for another tier or another participant", async () => {
    const { create, mayarCreate } = setup();
    const responses = [await create(HASH_A), await create(HASH_A, "paket_25k"), await create(HASH_B)];
    expect(responses.map((res) => res.status)).toEqual([201, 201, 201]);
    const ids = await Promise.all(
      responses.map(async (res) => ((await res.json()) as { transaction_id: string }).transaction_id),
    );
    expect(new Set(ids).size).toBe(3);
    expect(mayarCreate).toHaveBeenCalledTimes(3);
  });

  it("creates a new invoice once the earlier one has expired", async () => {
    const { create, mayarCreate, advance } = setup();
    const first = (await (await create(HASH_A)).json()) as { transaction_id: string };
    advance(3600 * 1000 + 1);
    const second = await create(HASH_A);
    expect(second.status).toBe(201);
    const secondBody = (await second.json()) as { transaction_id: string; reused: boolean };
    expect(secondBody.reused).toBe(false);
    expect(secondBody.transaction_id).not.toBe(first.transaction_id);
    expect(mayarCreate).toHaveBeenCalledTimes(2);
  });

  it("never hands back a transaction that was already paid", async () => {
    const { create, mayarCreate, kv } = setup();
    const first = (await (await create(HASH_A)).json()) as { transaction_id: string };
    const key = `tx:${first.transaction_id}`;
    const stored = JSON.parse((await kv.get(key)) ?? "{}") as Record<string, unknown>;
    stored.status = "PAID";
    await kv.put(key, JSON.stringify(stored));
    const second = await create(HASH_A);
    expect(second.status).toBe(201);
    const secondBody = (await second.json()) as { transaction_id: string };
    expect(secondBody.transaction_id).not.toBe(first.transaction_id);
    expect(mayarCreate).toHaveBeenCalledTimes(2);
  });
});

describe("POST /api/donate/create: daily cap", () => {
  const hashFor = (n: number) => n.toString(16).padStart(64, "0");

  it("refuses new invoices once the day is used up, but still hands back a live one", async () => {
    const { create, mayarCreate } = setup({}, { MAX_DAILY_DONATION_CREATES: "2" });
    expect((await create(hashFor(1))).status).toBe(201);
    expect((await create(hashFor(2))).status).toBe(201);
    const blocked = await create(hashFor(3));
    expect(blocked.status).toBe(429);
    expect(blocked.headers.get("Retry-After")).toBe("57600");
    const body = (await blocked.json()) as { error: string };
    expect(body.error).toBe("daily_quota_exceeded");
    expect((await create(hashFor(1))).status).toBe(200);
    expect(mayarCreate).toHaveBeenCalledTimes(2);
  });

  it("starts over on the next UTC day", async () => {
    const { create, advance } = setup({}, { MAX_DAILY_DONATION_CREATES: "1" });
    expect((await create(hashFor(1))).status).toBe(201);
    expect((await create(hashFor(2))).status).toBe(429);
    advance(86_400_000);
    expect((await create(hashFor(3))).status).toBe(201);
  });

  it("defaults to 150 when the variable is missing or malformed", async () => {
    const cases: Array<Record<string, string>> = [
      {},
      { MAX_DAILY_DONATION_CREATES: "abc" },
      { MAX_DAILY_DONATION_CREATES: "0" },
    ];
    for (const extraEnv of cases) {
      const { create, mayarCreate } = setup({}, extraEnv);
      for (let n = 1; n <= 150; n += 1) {
        expect((await create(hashFor(n))).status).toBe(201);
      }
      expect((await create(hashFor(999))).status).toBe(429);
      expect(mayarCreate).toHaveBeenCalledTimes(150);
    }
  });
});

describe("rate limiting through the bindings", () => {
  it("answers 429 with Retry-After once an IP is over the budget, without calling Mayar", async () => {
    const ip = new FakeLimiter(2);
    const { create, mayarCreate } = setup({ ip });
    expect((await create(HASH_A)).status).toBe(201);
    expect((await create(HASH_B)).status).toBe(201);
    const blocked = await create("c".repeat(64));
    expect(blocked.status).toBe(429);
    expect(blocked.headers.get("Retry-After")).toBe("60");
    const body = (await blocked.json()) as { error: string; message: string };
    expect(body.error).toBe("rate_limited");
    expect(mayarCreate).toHaveBeenCalledTimes(2);
    expect(ip.hits).toEqual([
      "donate:create:ip:203.0.113.7",
      "donate:create:ip:203.0.113.7",
      "donate:create:ip:203.0.113.7",
    ]);
  });

  it("gives each IP its own budget", async () => {
    const { create } = setup({ ip: new FakeLimiter(1) });
    expect((await create(HASH_A, "kopi_10k", "198.51.100.1")).status).toBe(201);
    expect((await create(HASH_B, "kopi_10k", "198.51.100.2")).status).toBe(201);
    expect((await create(HASH_B, "kopi_10k", "198.51.100.1")).status).toBe(429);
  });

  it("stops the whole route on the global binding", async () => {
    const global = new FakeLimiter(1);
    const { create } = setup({ global });
    expect((await create(HASH_A)).status).toBe(201);
    const blocked = await create(HASH_B, "kopi_10k", "198.51.100.9");
    expect(blocked.status).toBe(429);
    expect(global.hits).toEqual(["donate:create:global", "donate:create:global"]);
  });

  it("lets the request through when the limiter fails", async () => {
    const { create, mayarCreate } = setup({ ip: new FakeLimiter(0, true), global: new FakeLimiter(0, true) });
    expect((await create(HASH_A)).status).toBe(201);
    expect(mayarCreate).toHaveBeenCalledTimes(1);
  });

  it("reports on /health whether the deployed Worker actually has the bindings", async () => {
    const bare = await handleRequest(new Request("https://donate.test/health"), {}, {});
    expect(((await bare.json()) as { rate_limit: boolean }).rate_limit).toBe(false);
    const limiter = new FakeLimiter(6);
    const withBindings = await handleRequest(
      new Request("https://donate.test/health"),
      { IP_RATE_LIMITER: limiter, GLOBAL_RATE_LIMITER: limiter },
      {},
    );
    expect(((await withBindings.json()) as { rate_limit: boolean }).rate_limit).toBe(true);
    expect(limiter.hits).toEqual([]);
  });

  it("caps the unauthenticated buddy register the same way", async () => {
    const { post } = setup({ ip: new FakeLimiter(1) });
    const register = () => post("/api/buddy/register", { nickname: "Budi" });
    expect((await register()).status).toBeLessThan(300);
    expect((await register()).status).toBe(429);
  });
});
