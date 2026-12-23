# RunTime — Pre-UI Fix Prompts and Alpha/Beta/Stable Release Gates

**Target repo:** https://github.com/binjojoy/RunTime  
**Starting baseline:** `main` / `fc9cc80763d2f60b0cb54ee1e685fe14b6e0063f` / `0.3.6-alpha` / versionCode 14 / Room schema 8.  
**Scope:** Fix only confirmed correctness/data-integrity defects found in the 23 December 2026 audit. No UI redesign, new product features, broad refactoring or optimization work.

---

# PROMPT 0 — Reconcile the pre-UI status register and project documentation

**Priority: Mandatory before Fix #18. Documentation-only. Do not modify app source code, version values in Gradle, Room schemas or runtime assets.**

You are working in `https://github.com/binjojoy/RunTime`.

Before changing application code, inspect the current checked-out branch, HEAD, `git status`, latest GitHub release/tag, `app/build.gradle.kts`, Room schema and the following files:

- `not_fixed.md`
- `README.md`
- `AGENTS.md`
- `genral_fix_instructions.md`
- `versioning_instructions.md`
- `.agents/rules/fix-workflow.md`
- `.agents/rules/agents_concise.md`
- `.agents/rules/java-xml-guard.md`
- `.opencode/skills/runtime-version-management/SKILL.md`
- `.opencode/skills/runtime-verification-workflow/SKILL.md`
- relevant `.agents/skills/` and `.opencode/skills/` files that contain stale version/schema/actor rules

## 0.1 Current baseline is not negotiable without checking the checkout

Expected current state on `main`:

- HEAD: `fc9cc80763d2f60b0cb54ee1e685fe14b6e0063f` (Fix #17)
- `versionName`: `0.3.6-alpha`
- `versionCode`: `14`
- latest release tag: `v0.3.6-alpha`
- Room schema: `8`
- Fixes #1–#17 have been implemented and committed; Fixes #12–#17 are released as `0.3.1-alpha`–`0.3.6-alpha`.

If the checkout is newer, use actual HEAD and current Gradle/schema/release state instead. Do not switch branches or rewrite history.

## 0.2 Correct `not_fixed.md` rather than merely appending another section

The current file contains stale entries. In particular:

- Remove the pre-Fix #13 claims that live ETA is only initial ETA plus accumulated delay, lacks remaining-route speed/progress recalculation, or uses fixed 0.75 confidence. Fix #13 has implemented `LiveEtaProjection`, stable speed evidence and live per-stop timeline propagation.
- Re-evaluate Fix #3–#10 unchecked implementation bullets against current code and later Fix #11–#17 release records. Keep genuine manual/device/network verification outstanding, but do not label implemented code as absent.
- Preserve valid limitations and pending verification: no verified timetable/live schedule feed, no confirmed live traffic feed, no definitive bus identity, unmapped stops cannot be geo-matched, and real OSM/SAF/device checks are pending where release records say so.
- Keep the three confirmed new defects from the audit under `Not fixed`: route deletion can cascade-delete trip history; pending alighting confirmation is missing from process-death recovery; partial journeys can receive a full-destination expected duration.
- Keep Fix #15–#17 manual device checks open until the developer supplies actual results. A passing host test or release note does not equal a physical-device test.
- Audit the original checklist copied under `runtime_version_0.2.pdf – Missing Functions & Features Checklist`. Mark each item only when source evidence supports it. Do not infer visual implementation from the checkbox itself.
- Keep clear categories for `Implemented`, `Implemented — device/network verification pending`, `Accepted limitation/deferred`, and `Not fixed`, either via headings or clear wording. Do not use an unchecked box to represent all four states.
- Maintain a `Fixed` section with concise entries for Fixes #1–#17 and the verification evidence available. Preserve historical release/test counts accurately; do not invent a device result.

## 0.3 Correct stale documentation

- Update `README.md` version/status references from `0.2.x-alpha` to the actual current version. Correct claims that imply guaranteed offline route calculation, live traffic or verified timetables. Distinguish locally saved/offline route access from network-dependent OSM search/routing and heuristic ETA from verified live data.
- Update stale Room schema v6 / migration 1–6 statements in `genral_fix_instructions.md` to schema 8 and the actual migration chain through 7→8. Remove duplicated contradictory baselines while preserving the original Java/XML architecture and data-protection rules.
- Update `.agents/rules/fix-workflow.md` from the stale post-Fix #14 `0.3.3-alpha` baseline to the current source of truth, and keep `main` as the current default branch without claiming that an obsolete branch is the default.
- Update `.opencode/skills/runtime-version-management/SKILL.md` current baseline to `0.3.6-alpha` / code14 / schema8. Do not leave `0.3.0-alpha` as current.
- Reconcile actor rules so they say one unambiguous thing: the agent implements and runs the prescribed host build/tests; the developer performs manual phone/network testing and gives the green flag; after that, the agent performs the commit/push/tag/release sequence only when the developer says to do so. Do not claim that manual device work was performed by the agent.
- Add a beta/stable release-gate section from the guidance at the end of this document. All releases through the current work and UI phase remain `-alpha` unless the beta entry gate is explicitly met and the developer authorizes a beta milestone.
- Do not rewrite historical audit artifacts or old release notes to pretend they were written against the latest code. Label them as historical snapshots instead.

## 0.4 Output

Return the complete changed documentation files and a concise diff summary. Do not edit `app/src/**`, Gradle version values, Room schemas or assets. Do not commit/push/release. Stop for developer review before Fix #18.

---

# Beta and Stable release gates

**Every release remains `-alpha` until the Beta entry criteria below are met.** Fixes #18–#20 and `0.4.0-alpha` are still alpha milestones. A version number or a passing unit-test count alone is not a reason to switch the suffix.

## Continue Alpha while

- Functional fixes are still being implemented or data-integrity defects remain.
- UI redesign and interaction behaviour are still changing.
- Device/network/migration verification for critical flows is incomplete.
- `not_fixed.md` has stale/conflicting status or unclassified known issues.

## Beta entry gate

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

Suggested first beta naming: `0.9.0-beta.1`, then `0.9.0-beta.2` as needed. Keep Android `versionCode` strictly increasing; assign the next unused code at the time of release, never reuse a code already distributed.

## Stable 1.0.0 gate

Promote to `1.0.0` only when:

1. Beta feedback is triaged and all release-blocking issues are fixed. No known P0/P1 defects remain, and there are no unresolved recurring P2 defects in primary journeys.
2. At least one full beta cycle has completed with real users/commutes, and the final release candidate passes the entire regression, instrumentation, migration and device checklist again.
3. Existing user data upgrades non-destructively from supported released schemas. Route, bus, trip, stop-log, telemetry and suggestion references remain coherent after upgrades and backup/export operations.
4. Permission, location, background/foreground and OEM handoff behaviour is honest and verified. Battery restrictions or missing permissions never create fake tracking success.
5. Exported user data opens correctly and all delete/edit operations preserve unrelated data. Privacy/local-only claims match actual network and storage behaviour.
6. The production signing key and release artifact process are stable. Release APK is not debug-signed; version name, version code, package ID, signing certificate, checksum and release notes are verified before publication.
7. Release notes list known limitations (no verified live timetable, no confirmed live traffic feed, no guaranteed bus-identity detection unless these were separately implemented and verified).

Stable release naming: `1.0.0` (no `-alpha` or `-beta` suffix), with the GitHub release marked as a normal release, not a prerelease.

## Version numbering after the current release

Assuming one APK per milestone and no extra distributions:

| Milestone | Version | Proposed code | Scope |
|---|---|---:|---|
| Current | `0.3.6-alpha` | 14 | Fix #17, current baseline |
| Fix #18 | `0.3.7-alpha` | 15 | Protect route-linked trip history |
| Fix #19 | `0.3.8-alpha` | 16 | Pending alighting choice recovery |
| Fix #20 | `0.3.9-alpha` | 17 | Partial journey expected-duration correctness |
| UI phase | `0.4.0-alpha` | 18 | UI work, only after pre-UI fixes pass |
| Later alpha milestones | `0.4.x-alpha` etc. | next unused | UI iterations and stabilization before beta |
| First beta (only after entry gate) | `0.9.0-beta.1` | next unused | Candidate for wider testing |
| Stable | `1.0.0` | next unused | Production-quality release |

This is a proposed mapping, not a license to bump versions now. If an extra APK is distributed at any point, allocate the next unused integer and shift future codes upward. Do not pre-assign a final beta/stable code until the actual release history is checked.

---

## Handoff decision

The immediate pre-UI work is **Prompt 0, Fix #18, Fix #19 and Fix #20**. After those are implemented and verified, the remaining gate before UI handoff is the outstanding device/network/instrumentation verification—not another round of speculative feature additions. All milestones remain `-alpha` until the explicit Beta entry gate is satisfied and the developer approves a beta release.
