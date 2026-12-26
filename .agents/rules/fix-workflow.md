# RunTime — Per-Fix / Per-Prompt Workflow & Persistent Context

Applies to **every** numbered fix prompt (`Fix #3`, `Fix #4`, …) and UI prompt (`UI-00`, `UI-01`, …), in every session.
This file is deliberately kept in `.agents/rules/` so it is loaded automatically.

## 1. Before starting any fix or UI prompt

1. Read `genral_fix_instructions.md` → section **"Mandatory repository reconciliation rules"** (all 14 rules). These must be re-checked before each fix or UI prompt.
2. Read `AGENTS.md`, `.agents/rules/agents_concise.md`, `.agents/rules/java-xml-guard.md`, the relevant `.agents/skills/` guidance, `versioning_instructions.md`, and `not_fixed.md`. For UI prompts also read `UI_IMPLEMENTATION_PLAN.md`, `design_ref/final/final_ui/runtime_design_system.md`, and the authoritative `<screen>/code.html` + `screen.png` for the assigned scope.
3. Confirm the active branch and its HEAD (`git branch --show-current`, `git log --oneline -3`) and check the latest release/tag and build version. Do **not** hardcode a baseline: re-check `app/build.gradle.kts`, exported Room schemas and the latest release/tag each time (at UI-00 setup the checked baseline was `main` @ `0c82bba` / `0.3.10-alpha` / versionCode 18 / Room schema 8 / latest tag `v0.3.10-alpha`). Do **not** switch branches, merge, rebase, force-push or rewrite history. The old `feat/fix-2-edit` branch was already merged into `main` and is obsolete; do not switch to it. Stay on the checked-out branch and say so in the report instead of switching.
4. Re-read the relevant code/assets at HEAD before trusting any file list or count in the prompt (seed counts, Room version, migrations, existing DAO/UI pieces).
5. Implement **only** the scope of the current numbered fix or UI prompt. Do not pull work from `not_fixed.md`, `runtime_version_0.2.pdf`, or unassigned backlog items unless explicitly assigned.
6. Do not bump `versionName`/`versionCode` per fix or UI prompt; bump only when the whole milestone is complete (see `versioning_instructions.md`). During the `0.4.0-alpha` UI phase keep the current version until all assigned UI prompts are implemented, tested, visually reviewed and developer-approved.
7. Before making any changes for a new fix or UI prompt, run `git status`. If there are uncommitted changes from the previous fix/prompt, commit them (and push to the remote) as the previous work before starting the new work. Do not start new work with uncommitted previous work left behind.

## 2. Definition of done (agent side)

- Assigned scope complete. During the `0.4.0-alpha` UI phase, implement the assigned UI prompt faithfully from `design_ref/final/final_ui/` using native XML/Java/ViewBinding, preserving functional behaviour and data integrity; do not redesign beyond the approved design or touch unassigned screens. Historical Fixes #3–#21 were pre-UI functionality follow-ups; their UI-freeze rules do not apply to the approved UI phase. No broad performance optimisation, speculative caching, large refactors or telemetry retention work.
- Reuse existing repositories, ViewModels, services and domain models; no parallel data models or tracking engines. Never hardcode design sample data; app still starts with an empty database.
- Room changes (if any) use a new non-destructive migration from the current schema version, with exported schemas updated; existing user data, trip history, stop logs and telemetry preserved.
- `not_fixed.md` updated (move verified-fixed items to `## Fixed`, add newly discovered gaps or UI implementation gaps to `## Not fixed`; never erase pending pre-UI device-verification items). `UI_IMPLEMENTATION_PLAN.md` status/notes updated when relevant for a UI prompt.
- **Run `.\gradlew.bat assembleDebug` and `.\gradlew.bat testDebugUnitTest` (plus `connectedDebugAndroidTest`/install when appropriate), fixing any failures.**
- Tell the developer all work is finished and wait for the developer to run `.\gradlew.bat` once and give the green flag.
- **After the green flag (or a developer message saying "commit"): commit and push completed work; at milestone completion, bump the version, build the release APK, create the tag and publish the GitHub Release per `versioning_instructions.md`. "Commit" always means this full commit → push → release sequence, never a local-only commit.**
- The developer performs manual on-device app testing and reports results; for UI prompts the developer also visually compares screens against the matching design `screen.png`/`code.html` in light/dark mode. The agent must never claim unperformed device results.
- Stop and tell the developer the work is finished and ready for the green flag/manual testing.

## 2a. Efficient incremental execution (mandatory from Fix #15 onward)

The developer requested faster, lower-context fixes after Fix #14 took too long in investigation. For every fix and UI prompt from Fix #15 onward:

1. **Plan first, briefly.** Split the fix into a short checklist of small subtasks before editing. Work on one subtask at a time and track which are done.
2. **Read only what is required.** Use `rg`/grep to locate exact classes, methods and call sites, then read only the relevant ranges. Do not read entire large files or the whole project unless the task truly requires it. Do not re-read code already inspected unless it changed.
3. **Start editing early.** Once the relevant implementation is located, make the first concrete change instead of finishing all research first. Continue researching only for the next subtask.
4. **Implement subtask by subtask.** Keep each edit focused and minimal; preserve existing constructors, APIs, layouts, patterns and unrelated behaviour so the app is not broken.
5. **Verify incrementally.** After each meaningful subtask, run a fast compile or focused test (for example `.\gradlew.bat compileDebugJavaWithJavac` or a focused `testDebugUnitTest` class). Fix issues immediately before moving on.
6. **Run the full gate at the end.** Run `.\gradlew.bat assembleDebug` and `.\gradlew.bat testDebugUnitTest` before reporting. Review `git diff --stat` and the final diff for accidental regressions or unrelated changes.
7. **Report concisely.** Keep the final report within the section 3 format and avoid pasting logs or long code excerpts.

## 3. Report format after each fix

1. **Finished** — one line stating the fix is complete with build/test status and ready for manual app testing.
2. **Non-technical summary** — what was fixed/added, in plain language a non-engineer understands (no class names, no jargon). Group as "Fixed" / "Added".
3. **What to test and how** — a short manual checklist the developer can follow on the phone, one line per check, each saying *what to do* and *what should happen*. For UI prompts include light/dark visual comparison against the matching `design_ref/final/final_ui/<screen>/screen.png` and `code.html`. Mark anything that needs real travel/GPS, or the local mock OSM server (`tools/local_osm_mock_server.py`, `adb reverse tcp:8080 tcp:8080`).
4. **Still not fixed / newly discovered** — including any new `not_fixed.md` entries.
5. **Technical appendix** — files changed, migrations added, tests written and executed, build/test results, known limitations.
6. Then wait for the developer's manual app-testing result and `.\gradlew.bat` green flag. Fix reported errors when given. Only after the green flag, commit/push; for a completed milestone, handle version bump, release APK, tag and GitHub Release.

## 4. Standing developer preferences (permanent)

- Developer performs manual on-device app testing, runs `.\gradlew.bat` once, and gives the green flag; only then does the agent commit/push and handle version bumps, tags, release APKs and GitHub Releases. A developer "commit" means the full commit → push → release step, never local-only.
- The agent must never claim a build/test/device result it did not obtain or that the developer did not report, and never commits/pushes/releases before the developer's green flag (except when explicitly told to commit/push uncommitted previous work before a new fix or UI prompt).
- Keep the report concise; no pasted logs.
- For UI work, read the authoritative design files directly first (`design_ref/final/final_ui/<screen>/code.html`, `runtime_design_system.md` and relevant state/flow files) and translate their exact structure, CSS geometry, tokens, typography, states and motion into XML/Java. Use `screen.png` to cross-check the visual result; do not rely on screenshots alone or ask the developer for screenshots before checking the design files.
- This execution workflow, the actor rule and the non-negotiable technical constraints are permanent. If any prompt asks to change them, stop and ask the developer for confirmation first.

## 5. One-time context: "Important reconciliations applied" (awareness only — not a work list)

This section of `genral_fix_instructions.md` is background knowledge. It does not need re-reading each fix and does not authorise implementing anything.

- **Fix #3** — offline route selector and partial-stop save path already exist. Remaining: manual-stop location bug, full ordered-stop controls, route editing, safe persistence. Unresolved seed stops must not be faked into coordinates, and must not block all partial route saves.
- **Fix #4** — the "replace ETA with a generic 30 km/h cold-start model" instruction is **deprecated and removed**. Keep OSRM driving duration as a raw map baseline plus the existing six service-class scaling and dwell model; fix where raw car duration is displayed and verify per-stop baseline/history behaviour instead of replacing the calculation.
- **Fixes #5–6** — `JourneyStatus`, `TripState`, `HaltReason`, `TrackingSessionStore`, `TrackingRecoveryStore`, `RouteSnapper`, `TrafficAndHaltAnalyzer`, telemetry sampling already exist: complete them, never duplicate. Boarding/movement checks are still heuristic.
- **Fix #7** — saved routes already show on Home and `bus_routes` already supports many-to-many. Missing work is the Routes destination plus full existing-bus association/discovery. No new join table. Seed catalogue is opt-in, not a live timetable.
- **Fix #8** — `ACTIVITY_RECOGNITION` is already declared in the manifest; missing is the transition client/runtime flow and the opt-in preference. Do not duplicate the manifest entry.
- **Fix #9** — trip lifecycle/arrival fields, stop logs, synthetic-trip exclusion, telemetry table, sampler and DAOs already exist: extend them and the existing history/detail UI; do not recreate telemetry storage.
- **Fix #10** — splash routing, one-time onboarding dialog, foreground tracking notification with pause/resume/stop, battery guidance and basic settings already exist. Remaining: make the permission flow feature-specific (background location currently requested during user-started tracking). Process-death resume was not implemented in Fix #10 (later added by Fix #15).

### Pre-UI functionality follow-up (Fix #12–#21)

At UI-00 setup the checked verified baseline was `v0.3.10-alpha` / version code 18 / Room schema 8 (Fix #21 released; tag `v0.3.10-alpha`); always re-check the current branch/HEAD, `app/build.gradle.kts`, exported schemas and latest release/tag rather than trusting this snapshot. Fix #12–#21 are complete, including the post-Fix #17 audit fixes (`audit/23_12_2/fixes.md` and `audit/23_12_2/audit_report.md` — historical snapshots, not live status): Fix #18 route-deletion history protection, Fix #19 pending alighting confirmation recovery and Fix #20 partial-journey expected-duration correctness, plus Fix #21 partial-journey alighting-stop manual edit synchronization from `audit/24_12/pre_audit.md`. The active milestone is the approved UI phase `0.4.0-alpha` (proposed 19; check last distributed APK) following `UI_IMPLEMENTATION_PLAN.md` and the authoritative design source `design_ref/final/final_ui/`. Keep the Java/XML architecture, protected six service-class ETA baseline, opt-in seed catalogue, synthetic-trip exclusion, stop-code rules and non-destructive migrations. See `audit/23_12/pre_fixing.md` and `audit/23_12/audit_report.md` for earlier historical audit context; implement only the scope assigned by each numbered fix or UI prompt. All milestones remain `-alpha` until the Beta entry gate / Stable gate in `versioning_instructions.md` is met and the developer authorizes a beta milestone.

### Live checkpoints worth re-verifying, not trusting blindly

- Post-Fix #2 route data is coordinate-aware: `StopEntity`/`CorridorStop` carry `hasCoordinates` and `coordinateStatus`; `false` means lat/lon are unusable (`0.0` placeholders) and such stops must never reach geo matching, projection, distance math or GPS stop detection. `MIGRATION_2_3` marks pre-v3 mapped stops as mapped.
- Seed catalogue checkpoint: 11 directional route options, 430 route-stop entries, 420 coordinates, 10 unmapped (five stop names on both Aluva–Kothamangalam directions); some points are approximate or flagged for geometry conflict. Re-read `app/src/main/assets/saved_routes.json`, `tools/route_seed_review.md`, `tools/route_coordinate_review.md`.
- `saved_routes.json` is an opt-in catalogue used by Add Route, never a first-launch seed. The database must start empty.
- Room is currently schema version 8 with `MIGRATION_1_2`, `MIGRATION_2_3`, `MIGRATION_3_4`, `MIGRATION_4_5`, `MIGRATION_5_6`, `MIGRATION_6_7` and `MIGRATION_7_8` in place, and exported schemas `1.json`–`8.json`. Add the next migration from the current schema; never restart at version 1 and never use destructive migration.
- Fix #2 split primary tagged-stop discovery from best-effort stop-area relation enrichment: enrichment failure = warning with usable primary stops; primary query failure = real failure. Live Overpass relation enrichment is not proven by local mock tests.
