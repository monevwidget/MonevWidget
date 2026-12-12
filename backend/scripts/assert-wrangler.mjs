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

// npm leaves out an optional package when its download fails, without failing the install. Wrangler then stops
// with a stack trace about a package it "could not find", so the missing binary is named here with its fix.
const BINARY_PACKAGES = {
  "darwin-arm64": "@cloudflare/workerd-darwin-arm64",
  "darwin-x64": "@cloudflare/workerd-darwin-64",
  "linux-arm64": "@cloudflare/workerd-linux-arm64",
  "linux-x64": "@cloudflare/workerd-linux-64",
  "win32-x64": "@cloudflare/workerd-windows-64",
};

const binaryPackage = BINARY_PACKAGES[`${process.platform}-${process.arch}`];
if (binaryPackage) {
  try {
    // Resolved the way workerd itself does, from workerd's own folder.
    const workerdPackage = require.resolve("workerd/package.json");
    createRequire(workerdPackage).resolve(`${binaryPackage}/package.json`);
  } catch {
    console.error(
      `${binaryPackage} is not installed, so Wrangler cannot start on this computer.\n` +
        "npm skips it without an error when its download fails. Fix: in backend/ run `npm ci` again.",
    );
    process.exit(1);
  }
}
