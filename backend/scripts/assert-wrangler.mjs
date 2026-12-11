// Runs before `wrangler deploy`. Wrangler older than 4.36 ignores the `[[ratelimits]]` bindings with a
// warning and uploads a Worker that limits nothing, so the version is a hard precondition, not a nicety.
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";

const require = createRequire(import.meta.url);
const MIN_MAJOR = 4;
const MIN_MINOR = 36;

function installedVersion() {
  for (const specifier of ["wrangler/package.json", "wrangler/wrangler-dist/package.json"]) {
    try {
      return require(specifier).version;
    } catch {
      // try the next location
    }
  }
  return null;
}

const version = installedVersion();
if (!version) {
  console.error("wrangler is not installed in backend/. Run `npm install` in backend/ first.");
  process.exit(1);
}

const [major, minor] = version.split(".").map((part) => Number.parseInt(part, 10));
if (Number.isNaN(major) || major < MIN_MAJOR || (major === MIN_MAJOR && (minor ?? 0) < MIN_MINOR)) {
  console.error(
    `wrangler ${version} is too old: the [[ratelimits]] bindings need ${MIN_MAJOR}.${MIN_MINOR} or newer, ` +
      "and an older Wrangler deploys the Worker without them (nothing would be rate limited).\n" +
      "Fix: in backend/ run `npm install`, then `npx wrangler --version` to confirm.",
  );
  process.exit(1);
}

console.log(`wrangler ${version} is new enough for the [[ratelimits]] bindings.`);
