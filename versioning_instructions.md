# RunTime — Versioning Instructions

## Version roadmap

| Version | Fixes / milestone | Version code | Scope |
|---|---|---:|---|
| `0.1.0-alpha` | Existing baseline | 1 | Original implementation; preserve permanently as the first GitHub release. |
| `0.2.0-alpha` | Development baseline | 2 | Starting point for the first development cycle. |
| `0.2.1-alpha` | Fixes 1–3 | 3 | Data models and trip lifecycle, route/stop data handling, manual stop editing. |
| `0.2.2-alpha` | Fix 4 | 4 | Realistic bus ETA and journey-time estimation. |
| `0.2.3-alpha` | Fixes 5–6 | 5 | Boarding detection, route progress, live tracking and tracking-state logic. |
| `0.2.4-alpha` | Fixes 7–8 | 6 | Routes/bus discovery and optional automatic bus detection. |
| `0.2.5-alpha` | Fixes 9–10 | 7 | Trip history and summaries, permissions, onboarding, settings and reliability. |
| `0.3.0-alpha` | Fix 11 | 8 | Integration, regression testing and end-to-end validation of the core functionality. Completed baseline; preserve. |
| `0.3.1-alpha` | Fix 12 | 9 | Developer GPS simulation correctness. |
| `0.3.2-alpha` | Fix 13 | 10 | Live remaining-route ETA and per-stop propagation. |
| `0.3.3-alpha` | Fix 14 | 11 | Partial journey / intermediate alighting. |
| `0.3.4-alpha` | Fix 15 | 12 | Process-death recovery and unfinished-session reconciliation. |
| `0.3.5-alpha` | Fix 16 | 13 | Route/history stop data isolation and active-edit guards. |
| `0.3.6-alpha` | Fix 17 | 14 | Permission/OEM settings handoff correctness. |
| `0.3.7-alpha` | Fix 18 | 15 | Refuse route deletion when any trip history references the route. |
| `0.3.8-alpha` | Fix 19 | 16 | Persist and safely re-evaluate pending stop/alighting confirmation across process death. |
| `0.3.9-alpha` | Fix 20 | 17 | Partial-journey expected-duration correctness (unavailable unless a trustworthy alighting-stop baseline exists). |
| `0.3.10-alpha` | Fix 21 | 18 | Partial-journey alighting-stop manual edit synchronizes trip-level end timestamps and exports. Verified baseline at UI-00 setup. |
| `0.4.0-alpha` | UI phase | 19 | Approved final UI implementation using the authoritative `design_ref/final/final_ui/` design, following `UI_IMPLEMENTATION_PLAN.md`; completed, developer-approved and released as tag `v0.4.0-alpha` (Room schema 8). |

The `0.4.0-alpha` milestone is complete and released with version code 19 (tag `v0.4.0-alpha`, Room schema 8). The published asset `RunTime-v0.4.0-alpha-debug.apk` is a debug-signed alpha APK, not a production-signed artifact. Always check the last distributed APK and release history before assigning any future code; if an additional APK is distributed inside a milestone, allocate the next unused integer and shift later codes upward. Never reuse a code. All releases remain `-alpha` until the Beta/Stable release gates below are explicitly satisfied and the developer authorizes a beta milestone; no further milestone code is pre-assigned until the next milestone is defined.

## Pre-UI functionality follow-up (Fix #12–#21)

After the `0.3.0-alpha` integration baseline, a post-Fix #11 audit identified six functional/data-integrity follow-ups to complete before the UI phase: simulator correctness (Fix #12), live remaining-route ETA and per-stop wiring (Fix #13), partial journey / intermediate alighting (Fix #14), safe interrupted-session recovery (Fix #15), route/history stop-data isolation and active-edit guards (Fix #16), and permission/OEM settings handoff (Fix #17). A post-Fix #17 audit (23 December 2026, `audit/23_12_2/` — historical snapshot only) confirmed three narrow correctness defects fixed in Fix #18–#20: route-deletion history protection (Fix #18), pending alighting choice recovery (Fix #19), and partial-journey expected-duration correctness (Fix #20). A follow-up pre-UI readiness audit (`audit/24_12/pre_audit.md`, 24 December 2026) found one remaining P2 integration defect fixed in Fix #21: editing a partial journey's actual alighting stop now synchronizes trip-level alighting/completion timestamps, analytics and exports while editing its planned destination still never fabricates a destination arrival. These follow-ups are functional correctness work only. All pre-UI functionality fixes #12–#21 are complete; the approved `0.4.0-alpha` UI phase following `UI_IMPLEMENTATION_PLAN.md` and the authoritative design source `design_ref/final/final_ui/` is now complete, developer-approved and released. The next release requires meeting the Beta entry gate below or a separately assigned alpha milestone; do not start a new version without a developer-assigned fix prompt and a fresh baseline check.

## UI phase (`0.4.0-alpha`)

- The approved final design is registered at `design_ref/final/final_ui/` (30 screen folders with `code.html` + `screen.png`, `runtime_design_system.md`, flowchart/state references and supporting `.txt` prompts). It is local design reference only and must never be embedded or shipped in the app.
- The UI prompts were executed in the order and scope tracked in `UI_IMPLEMENTATION_PLAN.md`: UI-00 setup, UI-01 bars, UI-02 live timeline, UI-03 compass/alerts, UI-04 Home, UI-05 Search, UI-06 Search Results, UI-07 Routes, UI-08 Add/Edit Route, UI-09 Add/Manage Bus, then secondary screens and final QA. All UI prompts through UI-15 are complete (historical prompt-plan snapshot).
- `versionName`/`versionCode` was not bumped for each UI prompt. The version stayed at the UI-00 setup baseline (`0.3.10-alpha` / versionCode 18 / Room schema 8) during incremental UI work. Always re-check HEAD, `app/build.gradle.kts`, exported schemas and the latest release/tag before assigning any future code.
- The milestone was closed to `0.4.0-alpha` (versionCode 19) after every assigned UI prompt was implemented, automated builds/tests passed, and the developer approved the milestone under the green-flag/commit actor rule (released as tag `v0.4.0-alpha` with debug-signed alpha APK asset `RunTime-v0.4.0-alpha-debug.apk`, Room schema 8). All alpha releases remain `-alpha`; the Beta entry gate and Stable gate below still apply.

## Beta and Stable release gates

**Every release remains `-alpha` until the Beta entry criteria below are met.** Fixes #18–#21 and `0.4.0-alpha` are still alpha milestones. A version number or a passing unit-test count alone is not a reason to switch the suffix. The developer must explicitly authorize a beta milestone after the gate is met.

### Continue Alpha while

- Functional fixes are still being implemented or data-integrity defects remain.
- UI redesign and interaction behaviour are still changing.
- Device/network/migration verification for critical flows is incomplete.
- `not_fixed.md` has stale/conflicting status or unclassified known issues.

### Beta entry gate

Create the first beta only after all of the following are true:

1. The UI phase is complete enough that the approved original product scope is functionally and visually present. No placeholder screens or broken primary flows remain.
2. All P0/P1 defects are closed. There are no known data-loss, trip-history corruption, duplicate-trip, false-completion or unsafe-recovery defects. P2 items are either fixed or explicitly accepted with a written reason.
3. `not_fixed.md` is reconciled. Every remaining item is identified as a known limitation, an outstanding verification task or an intentionally deferred feature—not a stale checkbox.
4. `assembleDebug`, unit tests, connected instrumentation tests and required migration tests pass on the final beta candidate. Test populated upgrade paths through Room schema 8 and any later schema, not only a fresh install.
5. Critical real-device journeys are verified: create/edit route, attach buses, start at origin and mid-route, pause/resume, stop dwell, skipped stops, GPS loss/rejoin, normal arrival, partial alighting, process death/recovery, route-history protection, permissions and notification actions.
6. Test on the intended minimum supported API level through an emulator/device, a current Android version, a standard Android device and Xiaomi/MIUI 14 (given the OEM-specific requirements). Verify the exact APK artifact that will be distributed.
7. Verify real Overpass/OSRM success and failure handling, manual stop lookup, SAF export files opening outside the app, and no false claims of live timetable/traffic/vehicle identity.
8. Run a real-world soak with repeated commutes and more than one tester where practical. A reasonable minimum is 2–4 weeks or two consecutive beta candidates with no P1 regression; the gate is stability evidence, not a calendar deadline.
9. Produce a properly signed **release** APK using the production signing key. The current alpha artifacts are debug APKs; a debug-signed APK is not a stable distribution artifact.

Suggested first beta naming: `0.9.0-beta.1`, then `0.9.0-beta.2` as needed. Keep Android `versionCode` strictly increasing; assign the next unused code at the time of release, never reuse a code already distributed. Do not pre-assign a final beta/stable code until the actual release history is checked.

### Stable 1.0.0 gate

Promote to `1.0.0` only when:

1. Beta feedback is triaged and all release-blocking issues are fixed. No known P0/P1 defects remain, and there are no unresolved recurring P2 defects in primary journeys.
2. At least one full beta cycle has completed with real users/commutes, and the final release candidate passes the entire regression, instrumentation, migration and device checklist again.
3. Existing user data upgrades non-destructively from supported released schemas. Route, bus, trip, stop-log, telemetry and suggestion references remain coherent after upgrades and backup/export operations.
4. Permission, location, background/foreground and OEM handoff behaviour is honest and verified. Battery restrictions or missing permissions never create fake tracking success.
5. Exported user data opens correctly and all delete/edit operations preserve unrelated data. Privacy/local-only claims match actual network and storage behaviour.
6. The production signing key and release artifact process are stable. Release APK is not debug-signed; version name, version code, package ID, signing certificate, checksum and release notes are verified before publication.
7. Release notes list known limitations (no verified live timetable, no confirmed live traffic feed, no guaranteed bus-identity detection unless these were separately implemented and verified).

Stable release naming: `1.0.0` (no `-alpha` or `-beta` suffix), with the GitHub release marked as a normal release, not a prerelease.

## Rules to follow

1. **Do not bump the version for every commit or prompt.** Keep the current version while implementing a milestone. Move to the next version only after all fixes assigned to that milestone are implemented and tests pass. Each version on this roadmap is published on GitHub after all fixes assigned to it are complete, built, and tested.
2. Set Gradle `versionName` to the exact version in the roadmap. Keep the `-alpha` suffix until the Beta/Stable release gates above are explicitly met and the developer authorizes the change.
3. `versionCode` must always increase for every APK distributed or published. Never reuse or decrease a code. The baseline `0.1.0-alpha` uses code `1`; start `0.2.0-alpha` at code `2`, then use the next available integer for each subsequent distributed build. Always re-check HEAD, `app/build.gradle.kts`, exported schemas and the latest release/tag for the current baseline (current released baseline `0.4.0-alpha` / code `19` / Room schema `8` / latest release `v0.4.0-alpha` (debug-signed alpha APK, not production-signed); at UI-00 setup the historical baseline was `0.3.10-alpha` / code `18` / Room schema `8` / latest release `v0.3.10-alpha`). If an additional APK is distributed inside a milestone, allocate the next unused integer and shift every later code upward.
4. Before marking a milestone complete, run the relevant unit tests and build checks. Do not bump the version or claim completion when required checks fail; report blockers instead.
5. **Actor rule:** The developer performs manual on-device app testing, runs `.\gradlew.bat` once, and gives the green flag. After the green flag, the agent runs Gradle builds/tests/installs, bumps versions at milestone completion, commits, pushes, creates tags, builds release APKs and publishes GitHub Releases per this file. A developer message of "commit" means the complete delivery step: commit, push, and release the applicable version/APK (bump, tag, GitHub Release with APK attached). The agent must never claim device results the developer did not report, commit/push/release before the developer's green flag (except when explicitly told to commit/push uncommitted previous work before a new fix), or overwrite/move an existing release tag, rewrite Git history, or force-push.
6. For each completed milestone, update the changelog/version references, run tests, bump the version, commit and push after the green flag; keep each milestone traceable to its commit.
7. Whenever all fixes assigned to a new version/milestone are implemented and tests pass, publish that version after the green flag: set Gradle `versionName`/`versionCode` per this roadmap and the last distributed APK, build the release APK for that version, create the matching Git tag (for example `v0.3.1-alpha`), publish a GitHub Release, and attach the APK. Do not publish from a failing or unverified build. The agent performs these steps after the developer's manual app testing and green flag.
8. Never overwrite or move an existing release tag, rewrite Git history, force-push, or reuse/decrease a `versionCode`. Preserve the `v0.1.0-alpha` baseline permanently.
9. The `0.2.x` / `0.3.x` phases focused on functionality, and the pre-UI fixes `0.3.1-alpha`–`0.3.10-alpha` are complete. The approved UI phase `0.4.0-alpha` is complete, developer-approved and released per `UI_IMPLEMENTATION_PLAN.md` (current baseline `0.4.0-alpha` / versionCode 19 / Room schema 8 / tag `v0.4.0-alpha`; debug-signed alpha APK, not production-signed). Future milestones bump only when assigned, complete, tested and developer-approved. All later alpha releases remain `-alpha` until the Beta entry gate is met and the developer authorizes a beta milestone.
10. Follow the repository's `AGENTS.md` and existing architecture constraints. Do not introduce unrelated refactors or dependencies as part of versioning.

## Milestone completion checklist (agent-executed with developer manual testing)

- [ ] All fixes assigned to the milestone are implemented.
- [ ] Relevant tests pass and the app builds successfully.
- [ ] `versionName` matches the roadmap.
- [ ] `versionCode` is higher than the last distributed APK's code.
- [ ] Changelog and version references are updated.
- [ ] Changes are committed and pushed without rewriting history.
- [ ] The release APK for this version is built, the matching Git tag and GitHub Release are published with the APK attached, and the release is verified.
- [ ] Developer manual app testing is reported/approved before release.
