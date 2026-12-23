---
name: runtime-verify-deploy
description: "RunTime end-of-phase verification gate is developer-performed (assembleDebug, testDebugUnitTest, optional connectedDebugAndroidTest/device install). Use to supply the manual checklist and summarize developer-reported results; the agent must not run Gradle, adb, or install APKs."
---

# RunTime Verification & Deploy Skill

## End-of-Phase Verification Gate (developer-performed, Windows PowerShell)
The developer runs both commands from the project root and fixes/reports all compilation or test failures before closing a phase:
1. `.\gradlew.bat assembleDebug`
2. `.\gradlew.bat testDebugUnitTest`

The agent must not run these commands. The agent only prepares the code/tests/`not_fixed.md` update and reports what the developer needs to verify.

## Device Checks (developer-performed)
- The developer checks attached physical devices using `adb devices` (falling back to `"$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" devices` if `adb` is not on `PATH`).
- If an authorized device is attached, the developer may install via `.\gradlew.bat installDebug` or `.\gradlew.bat connectedDebugAndroidTest` when requested. The agent never launches an Android emulator, installs APKs, or claims a device result.
- For OSM mock verification, the developer follows `tools/LOCAL_MOCK_TESTING.md` and `tools/local_osm_mock_server.py`; restore normal debug configuration and remove `adb reverse` after testing, and do not leave synthetic data in the real app database.

## Phase Completion Summary Format
Report concisely:
- Changed/created files with links.
- Tests authored (not executed by the agent), migrations added, and any known limitations.
- Manual verification checklist for the developer (what to do, expected result).
- Build/unit-test/device results only once the developer has reported them; never claim results the agent did not obtain.
