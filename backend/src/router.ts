import { handleDonateCreate } from "./handlers/donateCreate.js";
import { handleDonateStatus } from "./handlers/donateStatus.js";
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

  if (request.method === "GET" && (path === "/" || path === "/health")) {
    response = jsonResponse({
      service: "monevwidget-donations",
      status: "ok",
      tiers: Object.values(DONATION_TIERS).map((tier) => ({
        id: tier.id,
        amount: tier.amountIdr,
        label: tier.label,
        unlocked_themes: tier.unlockedThemes,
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
  } else {
    response = jsonError(404, "not_found", `Route not found: ${request.method} ${path}`);
  }

  return withCorsHeaders(response, allowedOrigin);
}
