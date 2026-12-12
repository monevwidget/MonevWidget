import { jsonError } from "./http.js";
import type { Env, RateLimiter, RuntimeDeps } from "./types.js";

/** Bucket names double as the prefix of the limiter key, so one binding serves several routes. */
export type RateLimitBucket = "donate:create" | "buddy:register" | "license:refresh" | "license:restore";

function pick(binding: RateLimiter | undefined, override?: RateLimiter): RateLimiter | null {
  return override ?? binding ?? null;
}

/** A limiter that fails never blocks a donor: the request goes through and the failure is logged. */
async function allows(limiter: RateLimiter | null, key: string): Promise<boolean> {
  if (!limiter) {
    return true;
  }
  try {
    const result = await limiter.limit({ key });
    return result.success !== false;
  } catch (err) {
    console.error("rate limiter unavailable, allowing request", err instanceof Error ? err.message : String(err));
    return true;
  }
}

function rateLimited(message: string): Response {
  const response = jsonError(429, "rate_limited", message);
  response.headers.set("Retry-After", "60");
  return response;
}

/**
 * Returns the `429` response when the caller is over the budget, or null when the request may continue.
 * Call it before reading the body or touching KV, so a blocked request costs nothing but the invocation.
 */
export async function enforceRateLimit(
  request: Request,
  env: Env,
  deps: RuntimeDeps,
  bucket: RateLimitBucket,
  message: string,
): Promise<Response | null> {
  const ip = request.headers.get("CF-Connecting-IP")?.trim() || "unknown";
  if (!(await allows(pick(env.IP_RATE_LIMITER, deps.ipRateLimiter), `${bucket}:ip:${ip}`))) {
    return rateLimited(message);
  }
  if (!(await allows(pick(env.GLOBAL_RATE_LIMITER, deps.globalRateLimiter), `${bucket}:global`))) {
    return rateLimited(message);
  }
  return null;
}
