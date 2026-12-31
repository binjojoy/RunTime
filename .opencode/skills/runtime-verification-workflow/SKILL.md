---
name: runtime-verification-workflow
description: "RunTime mandatory end-of-fix verification: agent-run build/unit-test gate, developer manual on-device app testing and local mock OSM server verification, changelog/evidence checks, not_fixed.md register updates, reporting format, commit/push, and milestone version bump/release. Use at the end of every fix, prompt, or milestone and for device/mock-server verification."
---

# RunTime Verification & Changelog Workflow

## Project references (checkpoint/reference only)
Repository: https://github.com/binjojoy/RunTime

- `runtime_version_0.2.pdf` — original missing-functions checklist (reference/checkpoint only).
- `not_fixed.md` — root checkpoint register of source-level gaps, accepted limitations, pending verification and historical completed fixes; reference/tracking only.
- `design_ref/final/final_ui/` — authoritative approved final UI design: 30 screen folders (`code.html` + `screen.png`), `runtime_design_system.md`, flowchart/state references and supporting `.txt` prompts. Local reference only; never embed or ship HTML/JS in the app.
- `UI_IMPLEMENTATION_PLAN.md` — historical UI prompt sequence/status (all complete through UI-15, released in `0.4.0-alpha`), module reuse map and verification requirements.
- `AGENTS.md` and `.agents/rules/java-xml-guard.md` — existing project implementation constraints.
- `audit/23_12/audit_report.md` and `audit/23_12/pre_fixing.md` — historical post-Fix #11 audit snapshot for Fix #12–#17 (background/reference only).
- `audit/23_12_2/audit_report.md` and `audit/23_12_2/fixes.md` — historical post-Fix #17 audit snapshot for Fix #18–#20 and beta/stable release gates (background/reference only; `not_fixed.md` is the live status register).
- Treat `not_fixed.md`, `runtime_version_0.2.pdf` and the audit reports as information-gathering and checkpoint files only; never implement items from them unless the user explicitly assigns them in a fix or UI prompt.

## Implementation workflow rules
- The approved `0.4.0-alpha` UI phase is complete, developer-approved and released (versionCode 19, Room schema 8, tag `v0.4.0-alpha`; published APK is debug-signed alpha, not production-signed), following `UI_IMPLEMENTATION_PLAN.md` and the authoritative design source `design_ref/final/final_ui/`. Keep functional correctness and data integrity from the completed pre-UI fixes #12–#21 intact. Keep the Java/XML architecture, full native XML/Java translation (no WebView, no dummy design data, reuse existing modules), and RunTime Sage Light/Dark/System scope. All releases remain `-alpha` until the Beta/Stable gates in `versioning_instructions.md` are met and the developer authorizes a beta milestone.
- Do not bump the version for individual prompts; no future version is pre-assigned. Check the last distributed APK before any future release and follow `versioning_instructions.md` (the `0.4.0-alpha` UI milestone is already closed and released).
- No broad performance optimisation, speculative caching, large refactors or telemetry retention policies as part of these prompts.
- The agent runs Gradle builds/tests/installs. After finishing a fix, the agent tells the developer all work is finished and waits for the developer to run `.\gradlew.bat` once and give the green flag; only after the green flag does the agent commit, push, bump versions at completed milestones, build release APKs, create tags and publish GitHub Releases. A developer message of "commit" means the full commit → push → release sequence, never a local-only commit. The developer performs manual on-device app testing only and reports results. The agent must never claim a phone/device result the developer did not report, and must check `git status` and commit/push any uncommitted previous work before starting a new fix.
- After each prompt, the agent reports the files changed, migrations added, tests authored and executed, actual build/test results, manual verification still required, and any remaining limitations; fix any failures it finds or that the developer reports.
- Follow the mandatory device, local mock server and changelog verification workflow below for every fix instruction and milestone.
- Maintain root `not_fixed.md` as a checkpoint register after every fix. Review it against the current build before finishing: add any unresolved issues under `Source-level items not implemented` or `Verification pending`, and move any item actually fixed and verified by the current build/developer under `Historical completed fixes` in the same file with a brief note. Do not mark unverified behaviour fixed.
- After every fix prompt, tell the user in plain, non-technical terms:
  - what was fixed or added by the current build
  - what is still not fixed or newly discovered, including any new `Not fixed` entries added to `not_fixed.md`
  Keep this summary concise and separate from technical implementation details.
- After all testing for a fix is finished and the fix is approved, commit and push the changes. Before starting the next fix, commit/push any previous uncommitted work. For a completed milestone, handle the version bump, release APK, tag and GitHub Release per `versioning_instructions.md`.

## Device, local mock server & changelog verification (manual app testing: developer; build/tests: agent)
The agent runs the Gradle builds/tests and installs; the developer performs manual on-device app testing and reports results.

1. Complete every requested code change first, run `.\gradlew.bat assembleDebug` and `.\gradlew.bat testDebugUnitTest`, and resolve any failures.
2. A failed network request, empty result, invalid data and successful response must stay distinguishable; never claim live Overpass/OSRM, real GPS travel, SAF export opening, or MIUI settings verification unless the developer performed it and recorded evidence.
3. If exercising OSM/network flows on a device, run the temporary PC-local mock OSM server from `tools/local_osm_mock_server.py` (see `tools/LOCAL_MOCK_TESTING.md`), expose it with `adb reverse tcp:8080 tcp:8080`, and install the debug APK built with `-PruntimeLocalOsmBaseUrl=http://127.0.0.1:8080 --no-configuration-cache`; restore the normal debug APK and remove the reverse rule after mocked testing unless explicitly asked otherwise.
4. On the phone, the developer verifies every item in the changelog/acceptance criteria manually — not just by compilation. For UI prompts, the developer also visually compares implemented screens against the matching `design_ref/final/final_ui/<screen>/screen.png` and `code.html` in light and dark mode. Exercise actual location/GPS behaviour whenever able; otherwise use the local mock server, mock-location tools, or clearly state which checks require real travel/manual testing.
5. Inspect evidence for device tests where available: live phone logs (`adb logcat`), local server request logs, app UI state/screenshots, and Room DB contents/schema. Confirm existing user data is preserved and migrations remain non-destructive.
6. Do not leave synthetic/mock test data in the user's real app database. Clean up after testing.
7. The final report should include: short summary of what is fixed/not fixed, files changed, migrations added, build/unit-test results, device verification performed (if any, developer-reported), unverified items with reasons, and remaining manual steps/limitations.
8. Update `not_fixed.md` after every fix or UI prompt before finishing: keep unresolved items under `Source-level items not implemented` or `Verification pending`, add newly discovered gaps, move verified fixed items under `Historical completed fixes` with a short note; never erase pending pre-UI device-verification items. Update `UI_IMPLEMENTATION_PLAN.md` only when relevant to an assigned prompt (it is a historical plan for the completed `0.4.0-alpha` UI phase).
9. Once testing is complete and the developer gives the green flag (after running `.\gradlew.bat` once) or says "commit", run the full delivery step: commit/push and, for a completed milestone, bump the version, build the release APK, create the tag and publish the GitHub Release per `versioning_instructions.md`. The `0.4.0-alpha` UI milestone is already closed and released; for future milestones do not bump per prompt and bump only at completed milestones per `versioning_instructions.md`.

## Verification gate
At the end of every fix, UI prompt or milestone, the agent completes code changes, runs `.\gradlew.bat assembleDebug` and `.\gradlew.bat testDebugUnitTest`, fixes any failures, and reports actual results. The developer performs manual app testing and reports results. The agent summarizes in non-technical terms what was fixed/added and what remains not fixed/newly discovered, then lists changed files, migrations added, tests authored and executed, build/test results, any unverified items with reasons, and manual test steps, then tells the developer all work is finished and waits for their `.\gradlew.bat` run and green flag. After the green flag, commit/push and perform the applicable milestone version bump, release APK build, tag and GitHub Release.
