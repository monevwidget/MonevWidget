export function jsonResponse(
  body: unknown,
  status = 200,
  extraHeaders: Record<string, string> = {},
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...extraHeaders,
    },
  });
}

export function jsonError(status: number, error: string, message: string): Response {
  return jsonResponse({ error, message }, status);
}

export function withCorsHeaders(response: Response, allowedOrigin = "*"): Response {
  const headers = new Headers(response.headers);
  headers.set("Access-Control-Allow-Origin", allowedOrigin);
  headers.set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
  headers.set("Access-Control-Allow-Headers", "Content-Type, Authorization, X-Mayar-Signature, X-Mayar-Token");
  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers,
  });
}
