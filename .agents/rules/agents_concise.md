# RunTime — Concise Instructions

- **Tech Stack**: Pure Java 17 + Android XML Views with ViewBinding. NO Kotlin source files, NO Jetpack Compose.
- **Architecture**: Local-first & offline-friendly (Room 2.8.5 with `annotationProcessor`, SQLite, SharedPreferences). Zero cloud, login, Firebase, or analytics.
- **Versioning**: Follow `versioning_instructions.md`. Active milestone mapping: `0.1.0-alpha` (vCode 1) to `0.4.0-alpha` (vCode 9). Keep versions aligned.
- **Domain Rules**: 
  - Operators: KSRTC, PRIVATE, OTHER.
  - Service classes (6): ORD, FSLS, LS, FP, TT, SF.
  - Stop codes: Only STAND and MAJOR_HUB have `stopCode`; PASSING_STOP has `stopCode = null`.
  - First-launch: App must start completely empty (0 routes, 0 buses, 0 journeys).
- **Theme**: Material You 3 Expressive "RunTime Sage" (Light, Dark with Pitch Black `#1D1A05`, System).
- **Build & Test**: 
  - `.\gradlew.bat assembleDebug`
  - `.\gradlew.bat testDebugUnitTest`
- **Mandatory Workflow**: Before each fix read `.agents/rules/fix-workflow.md` + the "Mandatory repository reconciliation rules" in `genral_fix_instructions.md`. Then: complete code changes -> update `not_fixed.md` -> report (non-technical summary + manual test checklist) and stop. The developer runs `gradlew` and does device/mock-server verification; the agent never runs Gradle and never commits without explicit approval.
