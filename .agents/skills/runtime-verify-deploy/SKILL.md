---
name: runtime-verify-deploy
description: "RunTime end-of-phase verification gate: agent runs assembleDebug/testDebugUnitTest/optional connectedDebugAndroidTest and installs; developer performs manual on-device app testing only. Use for checklist and build/verification reporting."
---

# RunTime Verification & Deploy Skill

## End-of-Phase Verification Gate (agent-run, Windows PowerShell)
The agent runs both commands from the project root and fixes all compilation or test failures before closing a phase/reporting:
1. `.\gradlew.bat assembleDebug`
2. `.\gradlew.bat testDebugUnitTest`

The agent may also run `.\gradlew.bat installDebug` or `.\gradlew.bat connectedDebugAndroidTest`, and builds the release APK when a milestone is ready to publish. The developer performs manual on-device app testing, runs `.\gradlew.bat` once, and gives the green flag; the agent must never claim device results the developer did not report, and never commits/pushes/releases before the green flag. A developer "commit" means the full commit → push → release-APK sequence.

## Device Checks (developer-performed manual testing)
- The developer tests the installed app manually on the attached phone and reports the results. The agent may check `adb devices` and install the APK, but does not claim manual test results.
- For OSM mock verification, use `tools/LOCAL_MOCK_TESTING.md` and `tools/local_osm_mock_server.py`; restore normal debug configuration and remove `adb reverse` after testing, and do not leave synthetic data in the real app database.

## Phase Completion Summary Format
Report concisely:
- Changed/created files with links.
- Tests authored and executed, build/test results actually obtained, migrations added, and any known limitations.
- Manual verification checklist for the developer (what to do, expected result).
- Device/build results only once obtained; never claim results the agent did not obtain or the developer did not report.
- After the developer's manual testing, `.\gradlew.bat` run and green flag: commit/push and, for a completed milestone, version bump, release APK, tag and GitHub Release per `versioning_instructions.md`.
