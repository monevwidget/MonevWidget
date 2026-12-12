import { handleBuddy } from "./handlers/buddy.js";
import { handleDonateCreate } from "./handlers/donateCreate.js";
import { handleDonateStatus } from "./handlers/donateStatus.js";
import { handleLicenseRoute } from "./handlers/license.js";
import { handleMayarWebhook } from "./handlers/mayarWebhook.js";
import { jsonError, jsonResponse, withCorsHeaders } from "./http.js";
import { DONATION_TIERS } from "./tiers.js";
import type { Env, RuntimeDeps } from "./types.js";

export async function handleRequest(
  request: Request,
  env: Env,
  deps: RuntimeDeps = {},
): Promise<Response> {
  const allowedOrigin = env.ALLOWED_ORIGIN?.trim() || "*";

  if (request.method === "OPTIONS") {
    return withCorsHeaders(new Response(null, { status: 204 }), allowedOrigin);
  }

  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";

  let response: Response;

  try {
    response = await route(request, env, deps, path);
  } catch (err) {
    // A storage or provider failure (for example the KV write quota) must surface as a retryable 5xx
    // so Mayar redelivers the webhook and the app keeps polling, never as a half-written success.
    console.error("unhandled error", err instanceof Error ? err.message : String(err));
    response = jsonError(503, "temporarily_unavailable", "Service temporarily unavailable, please retry");
  }

  return withCorsHeaders(response, allowedOrigin);
}

async function route(request: Request, env: Env, deps: RuntimeDeps, path: string): Promise<Response> {
  let response: Response;

  if (request.method === "GET" && (path === "/" || path === "/health")) {
    response = jsonResponse({
      service: "monevwidget-donations",
      status: "ok",
      // false means the Worker went out without its [[ratelimits]] bindings, so nothing is rate limited.
      rate_limit: Boolean(env.IP_RATE_LIMITER && env.GLOBAL_RATE_LIMITER),
      tiers: Object.values(DONATION_TIERS).map((tier) => ({
        id: tier.id,
        amount: tier.amountIdr,
        label: tier.label,
        unlocked_themes: tier.unlockedThemes,
        legacy: tier.legacy === true,
      })),
    });
  } else if (path === "/api/donate/create") {
    response =
      request.method === "POST"
        ? await handleDonateCreate(request, env, deps)
        : jsonError(405, "method_not_allowed", "Use POST for /api/donate/create");
  } else if (path === "/api/webhook/mayar") {
    response =
      request.method === "POST"
        ? await handleMayarWebhook(request, env, deps)
        : jsonError(405, "method_not_allowed", "Use POST for /api/webhook/mayar");
  } else if (path === "/api/donate/status") {
    response =
      request.method === "GET"
        ? await handleDonateStatus(request, env, deps)
        : jsonError(405, "method_not_allowed", "Use GET for /api/donate/status");
  } else if (path === "/api/license/refresh" || path === "/api/license/restore") {
    response =
      request.method === "POST"
        ? await handleLicenseRoute(request, env, deps, path)
        : jsonError(405, "method_not_allowed", `Use POST for ${path}`);
  } else if (path.startsWith("/api/buddy/")) {
    response = await handleBuddy(request, env, deps, path);
  } else {
    response = jsonError(404, "not_found", `Route not found: ${request.method} ${path}`);
  }

  return response;
}
