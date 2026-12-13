# Group Tracking, Cat Avatars, Auto-Input Controls, and Repo Cleanup

*   **Author:** MonevWidget (`alkhrzmy`)
*   **Status:** Proposed
*   **Date:** 2026-12-13

--------------------------------------------------------------------------------

## Overview

MonevWidget v0.1.4 already ships 1-to-1 friend tracking (`Tracking Teman`), opt-in 23:50 auto-input (`Auto-Input`), a Rp10.000 single-bundle supporter license with seven bonus cats, and a documented README with screenshots. This design covers two tracks:

1. **Immediate repository cleanup:** Removing real personal data from README screenshots, adding homescreen widget screenshots, and clearing Claude `Co-Authored-By:` attribution in repository history.
2. **Next feature iteration:** Replacing 1-to-1 friend connections with Cloudflare D1 code-joined groups, displaying each member's verified active cat theme as their profile avatar, allowing configurable Auto-Input trigger hours (keeping daily-fresh draft safeguards intact), and adding opt-in hourly bundled group alerts starting at 19:30 WIB.

--------------------------------------------------------------------------------

## The Problem

1. **Personal Data in Public Screenshots:** `app/src/test/java/id/monev/widget/ui/dashboard/DashboardFixtures.kt` (`fullName = "Gymnastiar Al Khoarizmy"`, `companyName = "Set. BNSP"`, `positionName = "Data Science"`) and `app/src/test/java/id/monev/widget/ui/friends/FriendsFixtures.kt` (`nickname = "Gymnastiar"`) expose real user identity and workplace inside `docs/images/dashboard-checked-in.png`, `docs/images/dashboard-dark.png`, and `docs/images/friends.png`.
2. **Missing Widget Showcase:** `README.md` currently displays five in-app screens (`docs/images/*.png`) and no screenshots of the Android homescreen widget (2x2 or 4x2), even though the widget is the primary product surface.
3. **GitHub Contributors Attribution:** 46 commits across `main`, `feat/*`, `release/*`, and tags `v0.1.0`..`v0.1.4` contained `Co-Authored-By: Claude Code` / `Co-Authored-By: Claude Sonnet 5.5` trailers, which caused GitHub to display `claude` in the Contributors panel even though `collaborators` only includes `alkhrzmy`.
4. **High Friction in Pairwise Friend Tracking:** Pairwise `Tracking Teman` (`backend/src/handlers/buddy.ts`) requires `N * (N - 1) / 2` mutual request/accept handshakes, making the 200-friend supporter quota (`SUPPORTER_FRIEND_LIMIT = 200`) impractical for internship cohorts, while 1-KV-read-per-friend polling exceeds Cloudflare KV's 100,000 reads/day free-tier budget at 200 members.
5. **Missing Social Signal for Cat Themes:** `FriendCard` (`FriendsScreen.kt`) renders a plain monogram circle instead of the member's selected cat theme.
6. **Fixed Auto-Input Schedule:** `AutoSubmitSchedule` hardcodes `23:30` last-call and `23:50` submit, preventing users from choosing an earlier evening submission time.
7. **Passive Peer Accountability:** Missing-friend nudges today only appear when opening `Tracking Teman` (`BuddyStatusLogic.shouldNudge` after 17:30); there is no proactive group alert when cohort members have not checked in during evening hours.

--------------------------------------------------------------------------------

## Goals

*   Replace real personal and workplace strings in screenshot fixtures with fictional sample data and refresh `docs/images/*.png`.
*   Capture and embed homescreen widget screenshots (2x2 and 4x2) in `docs/images/` and `README.md`.
*   Keep repository history and future commits free of `Co-Authored-By: Claude*` trailers (historical rewrite completed at `dc89ea7`).
*   Replace 1-to-1 pairwise tracking with join-by-code groups backed by Cloudflare D1 (`BUDDY_DB`), supporting 5-member free groups and 200-member supporter groups in a single SQL query per refresh.
*   Show each member's server-verified active cat avatar (`theme_id`) beside their name using existing lightweight 256 px drawables.
*   Allow configuring Auto-Input submission time within safe evening bounds (`17:00`–`23:55`) while retaining `DRAFT_NOT_TODAY` and `DRAFT_DUPLICATE` protections.
*   Add opt-in hourly bundled group reminder alerts starting at 19:30 WIB that notify only for confirmed `NOT_FILLED` members (excluding `UNKNOWN`).

--------------------------------------------------------------------------------

## Non-Goals

*   Adding Firebase Cloud Messaging (FCM) or proprietary push SDKs that break the minimal APK budget or require Google Play Services.
*   Exposing participant cookies, SIAPkerja tokens, logbook prose, or real company names to group members.
*   Permitting reuse of previous-day templates or disabling duplicate-text safety checks in Auto-Input.

--------------------------------------------------------------------------------

## Resolved Decisions

*   **Git History Attribution:** Completed during scoping. 120 commits were rewritten via `git-filter-repo` (`Co-Authored-By: Claude*` stripped in 3.67s; backup bundle stored outside the repo; `main` at `dc89ea7` and tags `v0.1.0`..`v0.1.4` force-pushed to `origin`). Future commits must omit `Co-Authored-By:` trailers.
*   **Group Storage & Mode:** Cloudflare D1 (`BUDDY_DB`) replaces the 1-to-1 pairwise friend graph. Supporters (`kopi_10k`) unlock creating groups up to 200 members; free users are capped at 5 members.
*   **Previous-Day Template Reuse:** Rejected by author due to duplicate-submission and wrong-day risk. Only configurable Auto-Input trigger time is added.
*   **Cross-Member Group Notifications:** Hourly bundled digest notifications starting at 19:30 WIB, opt-in per group, counting only explicit `NOT_FILLED` statuses and skipping `UNKNOWN`.

--------------------------------------------------------------------------------

## Critical User Journeys (CUJs)

### CUJ 1: Group Creation, Join-by-Code, and Cat Avatar Display
*   **Given**: User A owns an active Supporter license and enables Tracking Grup; User B is a free user with an active theme (`default_cat` or bonus cat if Supporter).
*   **When**: User A creates a group ("Magang Batch 4") receiving invite code `GR-XXXX-YYYY`, and User B enters `GR-XXXX-YYYY`. Both phones sync daily attendance.
*   **Then**: User B joins immediately without pairwise acceptance; both see all group members in one fetch, rendered with each member's verified cat theme avatar (`40.dp` sprite), status chip, and streak.

### CUJ 2: Configurable Auto-Input Submission Window
*   **Given**: User enables Auto-Input, accepts the responsibility notice, and sets submission time to `22:00` WIB with a valid >=100-character daily draft saved for today.
*   **When**: Clock reaches `21:40` WIB and `GET /users/me/home` shows `has_attendance == false`.
*   **Then**: App shows the Last-Call notification at `21:40` with **Kirim Sekarang** / **Lewati Hari Ini**, and submits once at `22:00` WIB if neither skipped nor manually filled in the meantime. Previous-day drafts remain blocked (`DRAFT_NOT_TODAY` / `DRAFT_DUPLICATE`).

### CUJ 3: Opt-In Hourly Group Alert (19:30+)
*   **Given**: User enables alerts for group "Magang Batch 4", and Member C's device synced `NOT_FILLED` for today while Member D has not synced today (`UNKNOWN`).
*   **When**: `GroupCheckWorker` fires at `19:30` WIB.
*   **Then**: App posts one bundled notification listing only Member C (skipping Member D to avoid false alarms), with a tap action opening the group screen to send a WhatsApp nudge.

--------------------------------------------------------------------------------

## Technical Plan (Architecture)

```text
+--------------------------+        HTTPS + BuddyAuth         +-----------------------------+
| Android App (Kotlin)     | -------------------------------> | Cloudflare Worker           |
|                          |                                  |  - KV: Donations & Licenses |
| - FriendsScreen (Groups) | <------------------------------- |  - D1: groups, members,     |
| - AutoSubmitScheduler    |   1 JOIN query per group fetch   |        statuses + theme_id  |
| - GroupCheckWorker       |                                  +-----------------------------+
|   (19:30, 20:30, ...)    |
| - WidgetScreenshotTest   | ---> docs/images/*.png + README.md (anonymized + 2x2/4x2 widget)
+--------------------------+
```

### 1. Track 1 — README Anonymization, Widget Screenshots, and Commit Hygiene
*   Replace real user identity/workplace strings in `DashboardFixtures.kt` (`fullName`, `companyName`, `positionName`) and `FriendsFixtures.kt` (`nickname`) with generic Indonesian fictional sample data. Re-record Roborazzi baselines and re-crop `docs/images/dashboard-checked-in.png`, `docs/images/dashboard-dark.png`, and `docs/images/friends.png`.
*   Add homescreen widget screenshot generation (`WidgetScreenshotTest.kt`) producing `docs/images/widget-2x2.png` and `docs/images/widget-4x2.png`, and embed both inside `README.md`.
*   Add a local repository note / git commit-msg convention prohibiting `Co-Authored-By:` trailers so future commits keep GitHub Contributors clean.

### 2. Track 2A — Cloudflare D1 Group Tracking & Verified Cat Avatars (`backend/` + `app/`)
*   **D1 Schema (`backend/migrations/0001_groups.sql` & `backend/wrangler.toml` `BUDDY_DB` binding):**
    *   `buddies(handle PK, secret_hash, nickname, supporter, theme_id, date, status, streak, status_updated_at, created_at)`
    *   `groups(group_id PK, owner_handle, name, seat_limit, created_at)` where `seat_limit` is `200` when `owner.supporter == 1` (capped defensively at max `5` owned groups per Supporter to limit D1 abuse), else `5` (`max 1` owned group).
    *   `group_members(group_id, handle, joined_at, PRIMARY KEY(group_id, handle))` with secondary index on `handle`.
    *   Legacy 1-to-1 KV routes (`/api/buddy/friends`, `/request`, `/respond`, `/unlink`) are replaced by group routes under `/api/buddy/groups*` using the existing `Authorization: Buddy <handle>.<secret>` scheme. `DONATIONS_KV` remains dedicated to Mayar transactions, rate limiters, and Ed25519 license state.
*   **Group & Avatar Endpoints (`backend/src/handlers/buddy.ts` + `backend/src/buddy/store.ts`):**
    *   `POST /api/buddy/groups`: create group (`name`), computing `seat_limit` from verified `me.supporter`.
    *   `POST /api/buddy/groups/join`: join by `group_id` (`GR-XXXX-YYYY`) using an atomic seat-capacity check (`INSERT ... SELECT` checking `COUNT(*) < seat_limit` so concurrent joins cannot exceed 200).
    *   `POST /api/buddy/groups/rotate`: owner rotates invite code `group_id` without removing current members.
    *   `POST /api/buddy/groups/leave`: member exits; if the owner leaves and members remain, promote the oldest remaining member (preserving existing group or evaluating cap cleanly) or delete an empty group.
    *   `GET /api/buddy/groups`: single D1 JOIN per group returns caller's groups and each member's `{ handle, nickname, theme_id, date, status, streak, updated_at }`.
    *   `POST /api/buddy/status`: accepts optional `theme_id`. Server validates against canonical `THEME_IDS` (`default_cat`, `moci`, `chlowie`, `mbul`, `cimol`, `supri`, `bejo`, `bleki`) and clamps to `default_cat` unless `me.supporter == true`.
*   **Android Group Client & UI (`BuddyApiClient.kt`, `FriendsViewModel.kt`, `FriendsScreen.kt`):**
    *   Update `BuddyLocalStore` / domain models (`BuddyGroup`, `GroupMember` with `themeId: String = "default_cat"`).
    *   Sync active `themeId` on `AttendanceCheckWorker` status push and when `ThemeStoreViewModel` selects a new theme (only if buddy feature is enabled).
    *   Render each member's avatar via `MascotView(themeId = member.themeId, state = mascotStateFor(effectiveStatus), size = 40.dp, animate = false)`, falling back safely to `default_cat` on unknown IDs.
    *   Replace pairwise invite/pending request UI in `FriendsScreen.kt` with **Buat Grup**, **Gabung Kode Grup** (`GR-XXXX-YYYY`), group member list, per-group notification switch, owner invite-code rotation, and per-member WhatsApp nudge.

### 3. Track 2B — Configurable Auto-Input Trigger Time (`AutoInput.kt`, `AutoSubmitGuard.kt`, `AutoSubmitSchedulerImpl.kt`, `AutoSubmitScreen.kt`)
*   Add `submitHour: Int = 23` and `submitMinute: Int = 50` to `AutoSubmitSettings`. Clamp valid times to `[17:00, 23:55]` in participant's timezone so submissions stay evening-only and retain at least 4 minutes before Monev's `23:59` cutoff.
*   Replace hardcoded `AutoSubmitSchedule.SUBMIT` / `LAST_CALL` and `AutoSubmitGuard.EARLIEST_SCHEDULED` with pure functions `submitTime(settings)` and `lastCallTime(settings) = submitTime.minusMinutes(20)` plus `earliestScheduled = submitTime.minusMinutes(10)` (never crossing midnight).
*   Add a compact time selector row on `AutoSubmitScreen.kt` (`19:00`..`23:50` presets or time picker dialog) wired through `AutoSubmitViewModel`, re-arming `AutoSubmitScheduler.scheduleAll()` on change. Keep `AutoSubmitDraft.date == serverToday` and `lastSubmittedFingerprint` duplicate rejection unchanged.

### 4. Track 2C — Opt-In Hourly Group Reminder Worker (`GroupCheckScheduler`, `GroupCheckWorker`, `MonevNotificationHelper`)
*   Store `notifyGroupIds: Set<String>` in `BuddyLocalStore`.
*   When buddy tracking is enabled and `notifyGroupIds` is non-empty on a workday, `GroupCheckScheduler` arms evening checks starting at `19:30` (`19:30, 20:30, 21:30, 22:30` WIB) using `AlarmManager.setExactAndAllowWhileIdle` (when exact alarm permission is granted, otherwise WorkManager fallback) and cancels remaining slots once midnight passes or opt-in is cleared.
*   `GroupCheckWorker` skips non-workdays or inactive participant lifecycles, fetches `GET /api/buddy/groups`, filters opted-in groups, collects ONLY members where `effectiveStatus == FriendStatus.NOT_FILLED` (strictly excluding `UNKNOWN` and caller's own handle), and emits **at most 1 bundled summary notification** (`CHANNEL_GROUP_REMINDER`, `NOTIFICATION_ID_GROUP_REMINDER`) per trigger with tap deep-link to `FriendsScreen`.

--------------------------------------------------------------------------------

## Alternatives Considered

### Alternative A: Keep Group Tracking on Cloudflare KV Only
*   **Pros:** Zero new Cloudflare bindings (`wrangler.toml` stays on `DONATIONS_KV` only) and avoids adding D1 SQL migrations.
*   **Cons:** Reading 200 member keys per group refresh hits Cloudflare KV's 100,000 reads/day free quota quickly when cohorts poll hourly, nears the 1,000 subrequest per-invocation limit, and risks last-write-wins overwrite races if stored as a single shared JSON blob.
*   **Reason for Rejection:** Rejected by author: selected Cloudflare D1 so 200-member groups load in a single SQL JOIN without burning KV quota shared with donation polling.

### Alternative B: Keep 1-to-1 Pairwise KV Routes Alongside D1 Groups
*   **Pros:** Preserves compatibility with `v0.1.4` clients calling `/api/buddy/friends` without migration.
*   **Cons:** Splits membership and status queries across two databases (`KV` and `D1`) and retains `N * (N - 1) / 2` onboarding friction for legacy lists.
*   **Reason for Rejection:** Rejected by author: D1 groups replace the 1-to-1 pairwise model cleanly to keep backend storage and client UX unified.

### Alternative C: Add "Use Previous Day's Template" Checkbox to Auto-Input
*   **Pros:** Eliminates daily draft entry when a participant performs repetitive daily tasks.
*   **Cons:** Directly undermines existing `DRAFT_NOT_TODAY` and `DRAFT_DUPLICATE` protections in `AutoSubmitGuard.kt`, risking automated submission on unrecorded sick/leave days and mentor `NEEDS_REVISION` rejections from repeated identical logbooks.
*   **Reason for Rejection:** Rejected by author: too risky for compliance and mentor review; Auto-Input changes stay limited to configuring trigger time while requiring a fresh daily draft.

### Alternative D: FCM Push Server or Alerting on `UNKNOWN` Group Members
*   **Pros:** Push triggers could notify peers without client-side hourly polling, and alerting on `UNKNOWN` would catch friends whose phone battery killer blocked background sync.
*   **Cons:** FCM adds Google Play Services / Firebase dependencies (violating small-APK and zero-tracker goals), while alerting on `UNKNOWN` fires false notifications whenever a peer already checked in via web browser without waking the Android app.
*   **Reason for Rejection:** Rejected by author: chose opt-in hourly bundled local alerts (`19:30+`) limited strictly to confirmed `NOT_FILLED` statuses, keeping APK size minimal and suppressing false alarms.

### Alternative E: Block Only Future `Co-Authored-By:` Trailers Without Rewriting History
*   **Pros:** Keeps original commit SHAs for closed PRs (`#2`, `#4`, `#6`, `#8`) and tags `v0.1.0`..`v0.1.4`.
*   **Cons:** Leaves `@claude` permanently visible in GitHub's Contributors sidebar.
*   **Reason for Rejection:** Rejected by author: repo history contained only 125 commits across unprotected branches, making `git-filter-repo` + force-push fast (completed in 3.67s on `dc89ea7`).

--------------------------------------------------------------------------------

## Non-Functional Requirements

*   **Security & Privacy:** Never share `monev_access_token`, SIAPkerja cookies, company names, or logbook text between group members; server clamps `theme_id` using verified `supporter` status so paid avatars cannot be spoofed.
*   **Scale & Quotas:** D1 group JOIN reduces reads from `O(members^2)` KV calls to 1 SQL query per group fetch, staying well within Cloudflare D1 free tier (`5M rows read/day`). Limiting `seat_limit <= 200` and max `5` owned groups per Supporter prevents row-fanout abuse.
*   **APK Size & R8 Safety:** Member avatars reuse existing 256 px drawables (`<96.dp`); `GroupCheckWorker` (`CoroutineWorker`) and new `@Serializable` group DTOs must be covered by `app/proguard-rules.pro` and verified in `:app:assembleRelease`.
*   **Rollout & Compatibility:** Because D1 replaces legacy KV friend routes cleanly, returning `410 legacy_friends_retired` plus displaying an explicit update prompt in legacy `FriendsScreen` avoids silent 404 failures for `v0.1.4` clients after cutover.

--------------------------------------------------------------------------------

## Detailed Implementation Plan

### Target Files to Create / Modify

#### 1. `app/src/test/java/id/monev/widget/ui/dashboard/DashboardFixtures.kt` & `app/src/test/java/id/monev/widget/ui/friends/FriendsFixtures.kt` (Modify)
*   **Type / Scope:** Screenshot test fixtures.
*   **Proposed Changes:** Replace `"Gymnastiar Al Khoarizmy"`, `"Set. BNSP"`, `"Data Science"`, and `"Gymnastiar"` with fictional sample values (`"Raka Pratama"`, `"PT Nusantara Digital"`, `"Analis Data"`, `"Raka"`) so Roborazzi baselines and public README screenshots carry zero personal data.

#### 2. `app/src/test/java/id/monev/widget/widget/WidgetScreenshotTest.kt` (Create), `docs/images/widget-2x2.png` (Create), `docs/images/widget-4x2.png` (Create), `docs/images/*.png` (Modify), & `README.md` (Modify)
*   **Type / Scope:** Visual regression tests, documentation assets, and README showcase.
*   **Proposed Changes:** Re-record anonymized `docs/images/dashboard-checked-in.png`, `docs/images/dashboard-dark.png`, and `docs/images/friends.png` from Roborazzi outputs; add widget screenshot coverage/renders for 2x2 and 4x2 homescreen states; embed widget screenshots in `README.md` (`Tangkapan layar`) and update feature copy from pairwise friends to join-by-code groups plus configurable Auto-Input time.

#### 3. `backend/migrations/0001_groups.sql` (Create) & `backend/wrangler.toml` (Modify)
*   **Type / Scope:** Cloudflare D1 schema and Worker configuration.
*   **Proposed Changes:** Define D1 tables `buddies` (`handle`, `secret_hash`, `nickname`, `supporter`, `theme_id`, `date`, `status`, `streak`, `status_updated_at`, `created_at`), `groups` (`group_id`, `owner_handle`, `name`, `seat_limit`, `created_at`), and `group_members` (`group_id`, `handle`, `joined_at`, composite PK + handle index). Add `[[d1_databases]]` binding `BUDDY_DB` in `backend/wrangler.toml` while keeping `DONATIONS_KV` for Mayar orders, rate limits, and Ed25519 license state.

#### 4. `backend/src/types.ts` (Modify), `backend/src/buddy/types.ts` (Modify), `backend/src/buddy/auth.ts` (Modify), & `backend/src/buddy/store.ts` (Modify)
*   **Type / Scope:** Backend types, invite normalization, and D1 persistence layer.
*   **Proposed Changes:** Add `BUDDY_DB?: D1Database` to `Env`. Extend `BuddyIdentity` / `BuddyStatusRecord` with `theme_id` and add `BuddyGroup` / `GroupMember` models plus `MAX_OWNED_GROUPS_SUPPORTER = 5` and `MAX_OWNED_GROUPS_FREE = 1` limits. Extend `auth.ts` with `normalizeGroupCode` accepting `GR-XXXX-YYYY` / 8-char codes using `HANDLE_ALPHABET`. Replace KV prefix methods in `BuddyStore` with D1 SQL queries (`createGroup`, `joinGroupAtomic`, `rotateGroupCode`, `leaveGroup`, `getGroupsWithMembers` via single `JOIN`, and `upsertStatusIfChanged`).

#### 5. `backend/src/handlers/buddy.ts` (Modify) & `backend/src/router.ts` (Modify)
*   **Type / Scope:** Cloudflare Worker HTTP API handlers.
*   **Proposed Changes:** Keep `/api/buddy/register`, `/api/buddy/profile`, `/api/buddy/status`, and `/api/buddy/leave`; replace pairwise `/friends`, `/request`, `/respond`, `/unlink` with `/api/buddy/groups`, `/api/buddy/groups/create`, `/api/buddy/groups/join`, `/api/buddy/groups/leave`, and `/api/buddy/groups/rotate`. Enforce `theme_id` whitelist validation in `/status` (clamping to `default_cat` when `me.supporter == false`), enforce atomic `seat_limit` check in `/groups/join`, and return `410 legacy_friends_retired` if outdated clients call retired pairwise endpoints.

#### 6. `backend/test/buddy.test.ts` (Modify), `backend/README.md` (Modify), & `PLAN.md` (Modify)
*   **Type / Scope:** Backend Vitest suite and architecture documentation.
*   **Proposed Changes:** Add an in-memory D1 test shim mirroring `BUDDY_DB` SQL behavior; cover group creation (`5` free vs `200` supporter cap), concurrent join up to `seat_limit`, code rotation, owner departure, cat `theme_id` spoofing clamp for non-supporters, and single-query read shape. Document `wrangler d1 create` + `wrangler d1 migrations apply` steps in `backend/README.md` and update `PLAN.md`.

#### 7. `app/src/main/java/id/monev/widget/domain/repository/BuddyContracts.kt` (Modify) & `app/src/main/java/id/monev/widget/domain/usecase/BuddyStatusLogic.kt` (Modify)
*   **Type / Scope:** Android domain models, repository contract, and group alert filtering.
*   **Proposed Changes:** Replace `Friend` / `FriendRequest` pairwise contracts with `BuddyGroup`, `GroupMember` (including `themeId: String = "default_cat"`), and `BuddyRepository` methods (`createGroup`, `joinGroup`, `leaveGroup`, `rotateGroupCode`, `refresh`, `pushStatus`). Add `BuddyStatusLogic.collectNotFilledMembers(groups, notifyGroupIds, selfHandle, today, isWorkDay)` returning ONLY confirmed `NOT_FILLED` members (excluding `UNKNOWN` and `selfHandle`) and formatting bundled summary text + WhatsApp nudge strings.

#### 8. `app/src/main/java/id/monev/widget/data/remote/BuddyApiClient.kt` (Modify), `app/src/main/java/id/monev/widget/data/local/BuddyLocalStore.kt` (Modify), `app/src/main/java/id/monev/widget/data/repository/BuddyRepositoryImpl.kt` (Modify), & `app/src/main/java/id/monev/widget/ui/themes/ThemeStoreViewModel.kt` (Modify)
*   **Type / Scope:** Android network DTOs, local preferences, and repository sync.
*   **Proposed Changes:** Update `BuddyApiClient` DTOs and endpoints to `/api/buddy/groups*` and include `theme_id` in `pushStatus`. Store `notifyGroupIds: Set<String>` and `lastGroupAlertDate` per group in `BuddyLocalStore`. Update `BuddyRepositoryImpl` and `ThemeStoreViewModel` so active theme changes trigger a lightweight `pushStatus` sync when buddy tracking is enabled.

#### 9. `app/src/main/java/id/monev/widget/ui/friends/FriendsViewModel.kt` (Modify), `app/src/main/java/id/monev/widget/ui/friends/FriendsScreen.kt` (Modify), & `app/src/main/res/values/strings.xml` (Modify)
*   **Type / Scope:** Tracking Grup UI, member cat avatars, and notification toggle strings.
*   **Proposed Changes:** Replace invite/pending cards with Create Group / Join Group Code (`GR-XXXX-YYYY`), group member sections, owner code-rotation action, per-group notification opt-in switch (`Notifikasi 19:30+`), and per-member WhatsApp nudge button. Replace `FriendCard` monogram circle with `MascotView(themeId = member.themeId, state = mascotStateFor(effectiveStatus), size = 40.dp, animate = false)`. Update Indonesian strings in `strings.xml`.

#### 10. `app/src/main/java/id/monev/widget/domain/model/AutoInput.kt` (Modify), `app/src/main/java/id/monev/widget/domain/usecase/AutoSubmitGuard.kt` (Modify), & `app/src/main/java/id/monev/widget/worker/AutoSubmitSchedulerImpl.kt` (Modify)
*   **Type / Scope:** Configurable Auto-Input schedule domain & alarm scheduler.
*   **Proposed Changes:** Add `submitHour: Int = 23` and `submitMinute: Int = 50` to `AutoSubmitSettings`. Add `AutoSubmitSchedule.clampSubmitTime` (`17:00`..`23:55`), `submitTime(settings)`, and `lastCallTime(settings) = submitTime.minusMinutes(20)`. Update `AutoSubmitGuard` to derive `EARLIEST_SCHEDULED` from `submitTime.minusMinutes(10)` while preserving `LATEST_START = 23:57`, `DRAFT_NOT_TODAY`, and `DRAFT_DUPLICATE` blocks. Update `AutoSubmitSchedulerImpl` to arm exact alarms using `settings` instead of fixed constants.

#### 11. `app/src/main/java/id/monev/widget/ui/autosubmit/AutoSubmitViewModel.kt` (Modify) & `app/src/main/java/id/monev/widget/ui/autosubmit/AutoSubmitScreen.kt` (Modify)
*   **Type / Scope:** Auto-Input time configuration UI & ViewModel state.
*   **Proposed Changes:** Add `setSubmitTime(hour, minute)` in `AutoSubmitViewModel` (clamping `17:00..23:55`, persisting settings, calling `scheduler.scheduleAll()`, and formatting dynamic Last-Call/Submit messages). Add a time selector control (preset chips + time picker dialog) on `AutoSubmitScreen.kt` replacing static `"23:50"` strings with dynamic formatted times from `settings`.

#### 12. `app/src/main/java/id/monev/widget/worker/GroupCheckWorker.kt` (Create), `app/src/main/java/id/monev/widget/worker/GroupCheckScheduler.kt` (Create), `app/src/main/java/id/monev/widget/worker/AlarmReceiver.kt` (Modify), `app/src/main/java/id/monev/widget/worker/BootReceiver.kt` (Modify), `app/src/main/java/id/monev/widget/worker/MonevNotificationHelper.kt` (Modify), & `app/src/main/AndroidManifest.xml` (Modify)
*   **Type / Scope:** Hourly evening group check worker, alarms, and notification channel.
*   **Proposed Changes:** Implement `GroupCheckScheduler` scheduling hourly checks (`19:30, 20:30, 21:30, 22:30` in participant timezone) via `AlarmManager.setExactAndAllowWhileIdle` (when permitted, with WorkManager fallback) whenever `notifyGroupIds` is non-empty. Implement `GroupCheckWorker` (`CoroutineWorker`) reading cached participant lifecycle + `GET /api/buddy/groups` and posting at most 1 bundled notification on new channel `CHANNEL_GROUP_REMINDER` (`NOTIFICATION_ID_GROUP_REMINDER = 1006`) listing confirmed `NOT_FILLED` members. Register receiver action in `AndroidManifest.xml`, wire `BootReceiver`, and provide instance via `MonevApplication.kt` + `WidgetDependenciesBridge.kt`.

#### 13. `app/proguard-rules.pro` (Modify), `app/src/main/java/id/monev/widget/MonevApplication.kt` (Modify), & `app/src/main/java/id/monev/widget/widget/WidgetDependenciesBridge.kt` (Modify)
*   **Type / Scope:** DI wiring and R8 release keep rules.
*   **Proposed Changes:** Wire `GroupCheckScheduler` cleanly in `MonevApplication` and `WidgetDependenciesBridge`. Verify `app/proguard-rules.pro` retains `GroupCheckWorker` (`* extends androidx.work.CoroutineWorker`), new `@Serializable` DTOs (`id.monev.widget.data.remote.**` and `id.monev.widget.domain.repository.**`), and `RoomDatabase` constructors under R8 Full Mode.

#### 14. Android Unit & Screenshot Tests (`app/src/test/java/id/monev/widget/...`) (Create / Modify)
*   **Type / Scope:** Regression and UI snapshot test coverage.
*   **Proposed Changes:** Update `BuddyStatusLogicTest.kt`, `BuddyRepositoryImplTest.kt`, `FriendsViewModelTest.kt`, `FriendsContentBehaviourTest.kt`, `FriendsScreenshotTest.kt`, and `DashboardScreenshotTest.kt` for groups, cat avatars, and anonymized fixtures. Update `AutoSubmitGuardTest.kt`, `AutoSubmitViewModelTest.kt`, `AutoSubmitContentBehaviourTest.kt`, and `AutoSubmitScreenshotTest.kt` for custom schedule hours (`17:00..23:55`) and dynamic Last-Call math. Add `GroupCheckWorkerTest.kt` / `GroupCheckSchedulerTest.kt` verifying bundled alert deduplication and strict `UNKNOWN` exclusion.

### Verification Plan

*   **Backend Compilation, Tests & Bundle:** Run `npm run typecheck`, `npm test`, and `npx wrangler deploy --dry-run --outdir dist` inside `backend/` (0 errors, all Vitest suites passing).
*   **Android Unit Tests & Static Checks:** Run `./gradlew :app:testDebugUnitTest :app:lintDebug --console=plain` (0 test failures, 0 skipped, 0 Lint errors).
*   **Roborazzi Screenshot Baselines & README Sync:** Re-record Roborazzi goldens (`verifyRoborazziDebug` / `recordRoborazziDebug`) confirming fictional names/workplaces and widget 2x2/4x2 captures update cleanly under `docs/images/`.
*   **R8 Release Build Inspection:** Run `./gradlew :app:assembleRelease --console=plain` and verify `app/build/outputs/mapping/release/usage.txt` + `classes.dex` retain `GroupCheckWorker`, `WorkDatabase_Impl.<init>()`, and new group DTO serializers with APK size remaining compact (~3-6 MB).
*   **E2E / Device Smoke Check:** Apply D1 migration to staging/production Cloudflare Worker, install release build on physical device (`adb install -r`), verify group create/join by code, cat avatar rendering, custom Auto-Input alarm scheduling, and 19:30 group digest worker execution (`adb logcat`).

--------------------------------------------------------------------------------

*Drafted with EGM*
