#!/usr/bin/env node
// Canary for the one thing MonevWidget cannot control: Monev's undocumented API.
//
// It downloads the PUBLIC web app (HTML + JS chunks, no login, no API call) and checks that the endpoints and
// field names MonevWidget relies on are still present. A drift here shows up days before users complain.
//
//   node tools/monev-canary.mjs
//
// Exit codes: 0 = contract intact, 1 = something MonevWidget depends on is gone, 2 = the site could not be read
// (network or bot protection), which says nothing about the contract.

const ORIGIN = process.env.MONEV_ORIGIN ?? "https://monev.maganghub.kemnaker.go.id";
const MAX_FILES = 300;
const TIMEOUT_MS = 25_000;

/** [why it matters, needle (matched case-insensitively)] */
const NEEDLES = [
  ["check-in + daily log endpoint (Auto-Input POST)", "/attendances/with-daily-log"],
  ["attendance list endpoint", "/attendances"],
  ["daily log endpoint", "/daily-logs"],
  ["holiday endpoint", "/holidays"],
  ["profile endpoint (users/me)", "users/me"],
  ["token refresh endpoint", "auth/refresh"],
  ["survey endpoint (blocks attendance)", "/surveys"],
  ["survey blocking flag", "blocks_attendance"],
  ["log field activity_log", "activity_log"],
  ["log field lesson_learned", "lesson_learned"],
  ["log field obstacles", "obstacles"],
  ["home status field has_attendance", "has_attendance"],
  ["home status field is_holiday", "is_holiday"],
  ["home status field is_scheduled_off_day", "is_scheduled_off_day"],
  ["frontend build id header", "x-frontend-build-id"],
  ["build id source file", "version.json"],
  ["session token key read by the login screen", "monev_access_token"],
];

async function get(url, accept = "*/*") {
  const res = await fetch(url, {
    headers: { "user-agent": "Mozilla/5.0 (MonevWidget canary)", accept },
    signal: AbortSignal.timeout(TIMEOUT_MS),
    redirect: "follow",
  });
  return { status: res.status, text: await res.text() };
}

async function main() {
  let home;
  try {
    home = await get(`${ORIGIN}/`, "text/html");
  } catch (err) {
    console.log(`UNREACHABLE: ${err.message}`);
    return 2;
  }
  if (home.status !== 200 || !home.text.includes("/_nuxt/")) {
    console.log(`UNREADABLE: GET / answered ${home.status} without the app shell (blocked or changed).`);
    return 2;
  }

  // Breadth-first over the chunks referenced by the HTML and by each other.
  const queue = new Set(
    [...home.text.matchAll(/\/_nuxt\/([A-Za-z0-9._-]+\.js)/g)].map((m) => m[1]),
  );
  const seen = new Set();
  let corpus = home.text.toLowerCase();
  while (queue.size > 0 && seen.size < MAX_FILES) {
    const name = queue.values().next().value;
    queue.delete(name);
    if (seen.has(name)) continue;
    seen.add(name);
    try {
      const { status, text } = await get(`${ORIGIN}/_nuxt/${name}`, "application/javascript");
      if (status !== 200) continue;
      corpus += "\n" + text.toLowerCase();
      for (const m of text.matchAll(/["']\.\/([A-Za-z0-9._-]+\.js)["']/g)) {
        if (!seen.has(m[1])) queue.add(m[1]);
      }
    } catch {
      // One flaky chunk must not decide the verdict; missing needles will.
    }
  }
  console.log(`Read ${seen.size} script files (${Math.round(corpus.length / 1024)} KiB).`);
  if (seen.size < 10) {
    console.log("UNREADABLE: too few scripts were reachable to judge the contract.");
    return 2;
  }

  let version = "unknown";
  try {
    const v = await get(`${ORIGIN}/version.json`, "application/json");
    version = JSON.parse(v.text).build_id ?? "missing build_id";
  } catch {
    version = "version.json unreadable";
  }
  console.log(`Frontend build: ${version}`);

  const missing = NEEDLES.filter(([, needle]) => !corpus.includes(needle.toLowerCase()));
  for (const [why, needle] of NEEDLES) {
    console.log(`${missing.some(([, n]) => n === needle) ? "MISSING" : "ok     "}  ${needle}  (${why})`);
  }
  if (missing.length > 0) {
    console.log(`\nCONTRACT DRIFT: ${missing.length} item(s) MonevWidget depends on are no longer in the web app.`);
    return 1;
  }
  console.log("\nContract intact.");
  return 0;
}

// exitCode instead of process.exit(): exiting while fetch sockets are still closing aborts Node on Windows.
main()
  .then((code) => {
    process.exitCode = code;
  })
  .catch((err) => {
    console.log(`UNREACHABLE: ${err.message}`);
    process.exitCode = 2;
  });
