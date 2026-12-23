---
name: runtime-verification-workflow
description: "RunTime mandatory end-of-fix verification: developer-performed build/unit-test gate and device/local mock OSM server testing, changelog/evidence checks, not_fixed.md register updates, reporting format, and commit approval. Use at the end of every fix, prompt, or milestone and for device/mock-server verification."
---

# RunTime Verification & Changelog Workflow

## Project references (checkpoint/reference only)
Repository: https://github.com/binjojoy/RunTime

- `runtime_version_0.2.pdf` — original missing-functions checklist (reference/checkpoint only).
- `not_fixed.md` — root checkpoint register of non-UI gaps and missing functions; reference/tracking only.
- `runtime_final_1.zip` — UI designs, screen specifications, design system and interaction states.
- `AGENTS.md` and `.agents/rules/java-xml-guard.md` — existing project implementation constraints.
- `audit/23_12/audit_report.md` and `audit/23_12/pre_fixing.md` — post-Fix #11 audit context for the pre-UI follow-up Fix #12–#17; background/reference only.
- Treat `not_fixed.md`, `runtime_version_0.2.pdf` and the audit reports as information-gathering and checkpoint files only; never implement items from them unless the user explicitly assigns them in a fix instruction.

## Implementation workflow rules
- The current priority is core functionality and data integrity (including the pre-UI follow-ups Fix #12–#17). Keep the current Java/XML architecture and UI styling; the UI redesign remains deferred to `0.4.0-alpha`.
- No broad performance optimisation, speculative caching, large refactors or telemetry retention policies as part of these follow-ups.
- The agent never runs Gradle, installs APKs, claims phone/device results, commits, pushes, tags, builds release APKs, or publishes releases. The developer runs `.\gradlew.bat assembleDebug`, `.\gradlew.bat testDebugUnitTest`, and any required `.\gradlew.bat connectedDebugAndroidTest` / manual phone checks.
- After each prompt, the agent reports the files changed, migrations added, tests authored (not executed by the agent), manual verification still required, and any remaining limitations; the developer reports build/test failures for the agent to fix.
- Follow the mandatory device, local mock server and changelog verification workflow below for every fix instruction and milestone.
- Maintain root `not_fixed.md` as a checkpoint register after every fix. Review it against the current build before finishing: add any non-UI issues the current build still does not fix under `## Not fixed`, and move any item actually fixed and verified by the developer/current build under `## Fixed` in the same file with a brief note. Do not mark unverified behaviour fixed.
- After every fix prompt, tell the user in plain, non-technical terms:
  - what was fixed or added by the current build
  - what is still not fixed or newly discovered, including any new `Not fixed` entries added to `not_fixed.md`
  Keep this summary concise and separate from technical implementation details.
- After all testing for a fix is finished and the developer has approved the fix, ask whether the developer wants all changes committed before moving to the next fix. The developer commits/pushes only after explicit approval; the agent never commits.

## Device, local mock server & changelog verification (developer-performed)
Device and mock-server verification is performed manually by the developer, not the agent. The agent completes code changes and reports; the developer runs the Gradle build and tests the APK on the phone.

1. Complete every requested code change first, then notify the developer. The developer runs `.\gradlew.bat assembleDebug` and `.\gradlew.bat testDebugUnitTest` and reports/fixes failures for the agent to resolve.
2. A failed network request, empty result, invalid data and successful response must stay distinguishable; never claim live Overpass/OSRM, real GPS travel, SAF export opening, or MIUI settings verification unless the developer performed it and recorded evidence.
3. If exercising OSM/network flows on a device, the developer runs the temporary PC-local mock OSM server from `tools/local_osm_mock_server.py` (see `tools/LOCAL_MOCK_TESTING.md`), exposes it with `adb reverse tcp:8080 tcp:8080`, and installs the debug APK built with `-PruntimeLocalOsmBaseUrl=http://127.0.0.1:8080 --no-configuration-cache`; the normal debug APK is restored and the reverse rule removed after mocked testing unless explicitly asked otherwise.
4. On the phone, verify every item in the changelog/acceptance criteria manually — not just by compilation. Exercise actual location/GPS behaviour whenever able; otherwise use the local mock server, mock-location tools, or clearly state which checks require real travel/manual testing.
5. Inspect evidence for every device test: live phone logs (`adb logcat`), local server request logs, app UI state/screenshots, and Room DB contents/schema. Confirm existing user data is preserved and migrations remain non-destructive.
6. Do not leave synthetic/mock test data in the user's real app database. Clean up after testing.
7. The final report should include: short summary of what is fixed/not fixed, files changed, migrations added, build/unit-test results (developer-reported), device verification performed (if any, developer-performed), unverified items with reasons, and remaining manual steps/limitations.
8. Update `not_fixed.md` after every fix before finishing: keep unresolved items under `## Not fixed`, add newly discovered gaps, move verified fixed items under `## Fixed` with a short note.
9. Once testing is complete and the developer has approved the fix, the agent asks whether the changes should be committed; the developer commits/pushes only after explicit approval. The agent never commits, pushes, tags or publishes.

## Verification gate
At the end of every prompt or milestone, the agent completes code changes and reports. The developer runs `.\gradlew.bat assembleDebug` and `.\gradlew.bat testDebugUnitTest`, fixes/reports compilation or test errors, and performs device verification manually (phone connection, APK install, changelog verification, live logs, local mock server where applicable, and DB checks). The agent summarizes in non-technical terms what was fixed and what remains not fixed/newly discovered, then lists changed files, migrations added, tests authored (not executed), any unverified items with reasons, and manual test steps. After testing is complete and the developer has approved the fix, the agent asks whether the changes should be committed before moving to the next fix; the developer commits/pushes/tags/releases only after explicit approval.
