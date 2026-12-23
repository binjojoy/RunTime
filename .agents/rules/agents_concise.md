# RunTime — Concise Instructions

- **Tech Stack**: Pure Java 17 + Android XML Views with ViewBinding. NO Kotlin source files, NO Jetpack Compose.
- **Architecture**: Local-first & offline-friendly (Room 2.8.5 with `annotationProcessor`, SQLite, SharedPreferences). Zero cloud, login, Firebase, or analytics.
- **Versioning**: Follow `versioning_instructions.md`. Current verified baseline: `0.3.1-alpha` (vCode 9, Room schema 6; Fix #12 released). Pre-UI follow-up mapping: Fix #13 `0.3.2-alpha` (10), Fix #14 `0.3.3-alpha` (11), Fix #15 `0.3.4-alpha` (12), Fix #16 `0.3.5-alpha` (13), Fix #17 `0.3.6-alpha` (14); UI phase `0.4.0-alpha` (15). Keep versions aligned; the agent bumps, commits, pushes, tags and publishes releases when the milestone is complete and tested, per the actor rule below.
- **Domain Rules**: 
  - Operators: KSRTC, PRIVATE, OTHER.
  - Service classes (6): ORD, FSLS, LS, FP, TT, SF.
  - Stop codes: Only STAND and MAJOR_HUB have `stopCode`; PASSING_STOP has `stopCode = null`.
  - First-launch: App must start completely empty (0 routes, 0 buses, 0 journeys).
- **Theme**: Material You 3 Expressive "RunTime Sage" (Light, Dark with Pitch Black `#1D1A05`, System).
- **Build & Test**: The agent runs Gradle builds/tests (`.\gradlew.bat assembleDebug`, `.\gradlew.bat testDebugUnitTest`, optional `connectedDebugAndroidTest`/install) and fixes failures. The developer performs manual on-device app testing, runs `.\gradlew.bat` once, and gives the green flag; the agent never claims device results not reported by the developer.
- **Mandatory Workflow**: Before each fix read `.agents/rules/fix-workflow.md` + the "Mandatory repository reconciliation rules" in `genral_fix_instructions.md`. Before starting a new fix, check `git status` and commit (and push) any uncommitted previous work first. Then: complete code changes -> run builds/tests -> update `not_fixed.md` -> report (non-technical summary + manual test checklist for the developer) and stop. Wait for the developer's `.\gradlew.bat` run and green flag (a developer "commit" means the full commit → push → release sequence); only then commit/push and handle milestone version bump, release APK, tag and GitHub Release.
