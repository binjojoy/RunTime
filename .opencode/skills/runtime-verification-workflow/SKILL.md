---
name: runtime-verification-workflow
description: "RunTime mandatory end-of-fix verification: build/unit-test gate, user-performed device and local mock OSM server testing, changelog/evidence checks, not_fixed.md register updates, reporting format, and commit approval. Use at the end of every fix, prompt, or milestone and for device/mock-server verification."
---

# RunTime Verification & Changelog Workflow

## Project references (checkpoint/reference only)
Repository: https://github.com/binjojoy/RunTime

- `runtime_version_0.2.pdf` — original missing-functions checklist (reference/checkpoint only).
- `not_fixed.md` — root checkpoint register of non-UI gaps and missing functions; reference/tracking only.
- `runtime_final_1.zip` — UI designs, screen specifications, design system and interaction states.
- `AGENTS.md` and `.agents/rules/java-xml-guard.md` — existing project implementation constraints.
- Treat `not_fixed.md` and `runtime_version_0.2.pdf` as information-gathering and checkpoint files only; never implement items from either file unless the user explicitly assigns them in a fix instruction.

## Implementation workflow rules
- The current priority is core functionality, data integrity, application logic, route accuracy, tracking reliability and feature completeness.
- After each prompt, run the required build and unit-test commands, fix regressions, and report the files changed, migrations added, tests executed and any remaining limitations.
- Follow the mandatory device, local mock server and changelog verification workflow below for every fix instruction and milestone.
- Maintain root `not_fixed.md` as a checkpoint register after every fix. Review it against the current build before finishing: add any non-UI issues the current build still does not fix under `## Not fixed`, and move any item actually fixed and verified by the current build under `## Fixed` in the same file with a brief note.
- After every fix prompt, tell the user in plain, non-technical terms:
  - what was fixed or added by the current build
  - what is still not fixed or newly discovered, including any new `Not fixed` entries added to `not_fixed.md`
  Keep this summary concise and separate from technical implementation details.
- After all testing for a fix is finished and the user has given approval, ask the user whether all changes should be committed before moving to the next fix. Only commit or push after explicit approval.

## Device, local mock server & changelog verification (user-performed)
Device and mock-server verification is performed manually by the user (the developer), not automatically by the agent. The agent completes code changes and reports; the user runs the Gradle build and tests the APK on the phone.

1. Complete every requested code change first, then notify the user. The user runs `.\gradlew.bat assembleDebug` and `.\gradlew.bat testDebugUnitTest` themselves and fixes any failures.
2. If exercising OSM/network flows on a device, run the temporary PC-local mock OSM server from `tools/local_osm_mock_server.py` (see `tools/LOCAL_MOCK_TESTING.md`), expose it with `adb reverse tcp:8080 tcp:8080`, and install the debug APK built with `-PruntimeLocalOsmBaseUrl=http://127.0.0.1:8080 --no-configuration-cache`. Restore the normal debug APK and remove the reverse rule after mocked testing unless explicitly asked otherwise.
3. Install the APK on the phone, launch it, and verify every item in the changelog/acceptance criteria manually — not just by compilation. Exercise actual location/GPS behavior whenever able; otherwise use the local mock server, mock-location tools, or clearly state which checks require real travel/manual testing.
4. Inspect evidence for every device test: live phone logs (`adb logcat`), local server request logs, app UI state/screenshots, and Room DB contents/schema. Confirm existing user data is preserved and migrations remain non-destructive.
5. Do not leave synthetic/mock test data in the user's real app database. Clean up after testing.
6. The final report should include: short summary of what is fixed/not fixed, files changed, migrations added, build/unit-test results, device verification performed (if any), unverified items with reasons, and remaining manual steps/limitations.
7. Update `not_fixed.md` after every fix before finishing: keep unresolved items under `## Not fixed`, add newly discovered gaps, move verified fixed items under `## Fixed` with a short note.
8. Once testing is complete and the user has approved the fix, the agent asks whether all changes should be committed; commit or push only after explicit approval.

## Verification gate
At the end of every prompt or milestone, the agent completes code changes and reports. The user then runs `.\gradlew.bat assembleDebug` and `.\gradlew.bat testDebugUnitTest` themselves, fixes all compilation or test errors, and performs device verification manually (phone connection, APK install, changelog verification, live logs, local mock server where applicable, and DB checks). Summarize in non-technical terms what was fixed and what remains not fixed/newly discovered, then list changed files, migrations added, tests executed, any unverified items with reasons, and manual test steps. After testing is complete and the user has approved the fix, the agent asks whether all changes should be committed before moving to the next fix; commit or push only after explicit approval.
