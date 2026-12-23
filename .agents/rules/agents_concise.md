# RunTime — Concise Instructions

- **Tech Stack**: Pure Java 17 + Android XML Views with ViewBinding. NO Kotlin source files, NO Jetpack Compose.
- **Architecture**: Local-first & offline-friendly (Room 2.8.5 with `annotationProcessor`, SQLite, SharedPreferences). Zero cloud, login, Firebase, or analytics.
- **Versioning**: Follow `versioning_instructions.md`. Current verified baseline: `0.3.0-alpha` (vCode 8, Room schema 6). Pre-UI follow-up mapping: Fix #12 `0.3.1-alpha` (9), Fix #13 `0.3.2-alpha` (10), Fix #14 `0.3.3-alpha` (11), Fix #15 `0.3.4-alpha` (12), Fix #16 `0.3.5-alpha` (13), Fix #17 `0.3.6-alpha` (14); UI phase `0.4.0-alpha` (15). Keep versions aligned; agent never bumps, commits, pushes, tags or publishes independently.
- **Domain Rules**: 
  - Operators: KSRTC, PRIVATE, OTHER.
  - Service classes (6): ORD, FSLS, LS, FP, TT, SF.
  - Stop codes: Only STAND and MAJOR_HUB have `stopCode`; PASSING_STOP has `stopCode = null`.
  - First-launch: App must start completely empty (0 routes, 0 buses, 0 journeys).
- **Theme**: Material You 3 Expressive "RunTime Sage" (Light, Dark with Pitch Black `#1D1A05`, System).
- **Build & Test (developer-performed)**: 
  - `.\gradlew.bat assembleDebug`
  - `.\gradlew.bat testDebugUnitTest`
  - The agent never runs Gradle, installs APKs, or claims phone/device results.
- **Mandatory Workflow**: Before each fix read `.agents/rules/fix-workflow.md` + the "Mandatory repository reconciliation rules" in `genral_fix_instructions.md`. Then: complete code changes -> update `not_fixed.md` -> report (non-technical summary + manual test checklist) and stop. The developer runs `gradlew`, does device/mock-server verification, and performs any approved commit/push/release; the agent never commits without explicit approval.
