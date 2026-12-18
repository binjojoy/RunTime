---
name: runtime-verify-deploy
description: "Runs the RunTime Windows end-of-phase verification gate (assembleDebug, testDebugUnitTest), checks adb devices, optionally installs to an attached device, and summarizes results. Do not run automatically for read-only questions."
---

# RunTime Verification & Deploy Skill

## End-of-Phase Verification Gate (Windows PowerShell)
Run both commands from the project root and fix all compilation or test failures before finishing a phase:
1. `.\gradlew.bat assembleDebug`
2. `.\gradlew.bat testDebugUnitTest`

## Optional Device Deploy Check
- Check attached physical devices using `adb devices` (falling back to `"$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" devices` if `adb` is not on `PATH`).
- If an authorized device is attached and deployment is requested/appropriate, install via `.\gradlew.bat installDebug`.
- **Never launch an Android emulator** automatically.

## Phase Completion Summary Format
Report concisely:
- Build & unit test results (`assembleDebug`, `testDebugUnitTest`) and device install status (if applicable).
- List of changed/created files with links.
- Manual test steps for verifying the phase on a device.
