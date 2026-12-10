# Vendored skills: provenance and review

These skills were reviewed and copied (not installed through `npx skills add`) on 2026-12-10, so nothing here runs a
third-party installer and every file is pinned in git.

## Google `android/skills` (Apache-2.0)

- Source: https://github.com/android/skills at commit `3b5552aefa4cdf0fe5996a002ff4dea7f0e14fe9` (2026-12-08).
- Copied folders (verbatim, plus `LICENSE.txt` from the repo root in each): `glance-appwidget-updates-and-memory`,
  `jetpack-compose-performance`, `testing-setup`, `r8-analyzer`, `edge-to-edge`.
- Review: read both Glance SKILL.md files in full; the other three were checked with a pattern search for command
  directives, `allowed-tools`, network and shell calls (none found). `r8-analyzer` ships three Python scripts
  (`analyze.py`, `convert_pb_to_json.py`, generated `keep_radius_pb2.py`); they only read and write local files (no
  network, no subprocess).
- Not copied: `glance-canonical-layouts` (575 KB of sample templates; our widget is custom), `adaptive`, `navigation-*`,
  everything for cars, camera, identity, XR, Wear, TV, Play, device AI.

## `unslop-ui` (CC BY 4.0), adapted from heydamir/unslop

- Source: https://github.com/heydamir/unslop at commit `8091f22aaf303843caf45528541f746b4767e3de` (2026-12-05).
- The original is web-centric, and several of its aesthetic rules conflict with the playful cat-companion direction.
  `SKILL.md` therefore starts with an adaptation section that says the project direction wins on conflict, is manual-only
  (`disable-model-invocation: true`), has the "Story video" section removed, and vendors only `references/signs.md` and
  `references/tokens.md`. `SKILL.md.orig` is the untouched original.
- The scripts (`snapshot.mjs`, `story.mjs`, `story-path.mjs`) need headless Chrome, Playwright and ffmpeg and are not
  vendored. `agents/openai.yaml` and the reference images are not vendored.
- Licence text: `unslop-ui/LICENSE-CC-BY-4.0.txt`. Credit is kept in `SKILL.md`.
- Name note: the user-level skill `unslop` in `~/.claude/skills` is a different, prose-only skill; hence the rename.

## Not installed on purpose

Blender skills from skills.sh, `design-mobile-apps`, generic accessibility skills (the `design:accessibility-review`
skill already covers it), and the Blender MCP `generate_3d` Hunyuan path. See the plan for the reasons.
