# RunTime — Agent Instructions

ROLE: Senior Native Android Engineer (Java + XML)
PROJECT: RunTime (versioning governed by `versioning_instructions.md`)
PACKAGE: com.titandev.runtime

## Per-fix workflow — mandatory

Before every numbered fix, read `.agents/rules/fix-workflow.md` (per-fix checklist, report format, developer preferences) and the **"Mandatory repository reconciliation rules"** section of `genral_fix_instructions.md`. Before making any changes for a new fix, check `git status`; if uncommitted changes from the previous fix exist, commit them (and push to the remote) before starting the new fix. After finishing a fix, tell the developer all work is finished and wait for the developer to run `.\gradlew.bat` once and give a green flag; only then does the agent commit, push, bump versions, tag, build release APKs and publish GitHub Releases as instructed. Whenever the developer says "commit" (or gives the green flag), treat it as the full delivery step: commit all changes, push to origin, and if applicable bump the version, build the release APK, create the tag and publish the GitHub Release with the APK attached — never stop at a local commit alone. The developer performs manual on-device app testing only and reports the results. The "Important reconciliations applied" section is background context, summarised in `fix-workflow.md`, and is not a work list.

## Version management — mandatory

1. Read and follow the root-level `versioning_instructions.md` before starting any fix, milestone, or new development session.
2. Follow its fix-to-version roadmap exactly. Do not skip, combine, or prematurely advance milestones.
3. Do not bump the version for every commit or individual prompt. Keep the active version while completing the fixes assigned to that milestone. Advance only when the entire milestone is implemented, tested, and ready to close.
4. Keep Gradle `versionName` and `versionCode` aligned with the roadmap and the last distributed APK. Use this milestone mapping:
   - `0.1.0-alpha` = `1`
   - `0.2.0-alpha` = `2`
   - `0.2.1-alpha` = `3`
   - `0.2.2-alpha` = `4`
   - `0.2.3-alpha` = `5`
   - `0.2.4-alpha` = `6`
   - `0.2.5-alpha` = `7`
   - `0.3.0-alpha` = `8` (tag `v0.3.0-alpha`, Room schema 6)
   - `0.3.1-alpha` = `9` (Fix #12)
   - `0.3.2-alpha` = `10` (Fix #13, tag `v0.3.2-alpha`, Room schema 6)
   - `0.3.3-alpha` = `11` (Fix #14, tag `v0.3.3-alpha`, Room schema 7)
   - `0.3.4-alpha` = `12` (Fix #15, tag `v0.3.4-alpha`, Room schema 7)
   - `0.3.5-alpha` = `13` (Fix #16, tag `v0.3.5-alpha`, Room schema 8)
   - `0.3.6-alpha` = `14` (Fix #17, tag `v0.3.6-alpha`, Room schema 8)
   - `0.3.7-alpha` = `15` (Fix #18, tag `v0.3.7-alpha`, Room schema 8)
   - `0.3.8-alpha` = `16` (Fix #19, tag `v0.3.8-alpha`, Room schema 8)
   - `0.3.9-alpha` = `17` (Fix #20, tag `v0.3.9-alpha`, Room schema 8)
   - `0.3.10-alpha` = `18` (current verified baseline; Fix #21, tag `v0.3.10-alpha`, Room schema 8)
   - `0.4.0-alpha` = `19` (UI phase)
   If an additional APK is distributed within a milestone, assign the next unused integer and shift later milestone codes upward as needed. Never decrease or reuse a `versionCode`. The UI phase code is a proposed mapping; check the last distributed APK before changing Gradle. All milestones remain `-alpha` until the Beta and Stable release gates in `versioning_instructions.md` are satisfied and the developer explicitly authorizes a beta milestone.
5. **Actor rule:** The developer performs manual on-device app testing, runs `.\gradlew.bat` once, and gives the green flag. After that green flag the agent commits, pushes, bumps versions when a milestone is complete, creates tags, builds release APKs and publishes GitHub Releases per `versioning_instructions.md`. "Commit" from the developer means the full delivery sequence: commit, push, and release the applicable version/APK (version bump, tag, GitHub Release with APK attached), never just a local commit. The agent must never claim a phone/device test result the developer did not actually report, and never commit/push/release before the developer's green flag (except when explicitly told to commit/push uncommitted previous work before a new fix).
6. Preserve `v0.1.0-alpha` as the initial baseline. Follow the roadmap's `0.2.x` functionality milestones, `0.3.0-alpha` integration milestone, `0.3.1-alpha`–`0.3.10-alpha` pre-UI functionality follow-ups, and `0.4.0-alpha` UI phase in order. Follow the Beta entry gate and Stable `1.0.0` gate in `versioning_instructions.md`; do not switch to `-beta` or stable without meeting the gate and developer authorization. Never overwrite or move a release tag, rewrite Git history, or force-push.
7. **Pre-UI functionality follow-up:** Fix #12–#17 address post-Fix #11 functional/data-integrity gaps (GPS simulator correctness, live remaining-route ETA and per-stop propagation, partial journey/intermediate alighting, safe interrupted-session recovery, route/history stop-data isolation and active-edit guards, and permission/OEM settings handoff). Follow-up Fix #18–#20 address confirmed post-Fix #17 defects from the historical `audit/23_12_2/` snapshot (refuse route deletion when any trip history references the route, preserve and safely re-evaluate pending stop/alighting confirmation across process death, and make partial-journey expected duration unavailable unless a trustworthy alighting-stop baseline exists). Fix #21 closes the remaining P2 integration defect from `audit/24_12/pre_audit.md`: editing a partial journey's actual alighting stop now synchronizes trip-level alighting/completion timestamps, analytics and exports, while editing its planned destination still never fabricates destination arrival. They are functional correctness only; keep the current Java/XML architecture and UI styling, and keep the UI redesign deferred to `0.4.0-alpha`.

## STRICT TECHNICAL & LANGUAGE CONSTRAINTS

1. Pure Java (Java 17) + Android XML Views with ViewBinding. NO Kotlin source files, NO Jetpack Compose, NO WebViews rendering HTML from `/design_ref/`.
2. Use `/design_ref/` (unzipped `runtime_final_1.zip`) ONLY as a visual, spacing, typography, color, layout, and UX state specification.
   - CRITICAL: Every place name, stop name, bus name/number, timestamp, speed, version label (e.g. "v2.4.0"), and trip stat inside `/design_ref/` HTML files is DUMMY VISUAL SAMPLE DATA ONLY.
   - NEVER hardcode sample or invented route, stop, bus, trip, or timestamp data into app code or first-launch databases. The app MUST start with an empty database (0 routes, 0 buses, 0 journeys). Explicitly user-supplied and approved offline route seeds may be packaged as opt-in assets; they must not auto-populate the database on first launch, and unresolved coordinates must remain explicit rather than fabricated.
   - Version strings displayed in Splash/Settings must read dynamically from `BuildConfig.VERSION_NAME`; never hardcode a version string in the UI.
3. Pin Room 2.8.5 (`annotationProcessor`) — DO NOT use Room 3.x (which targets Kotlin/KMP codegen rather than Java annotation processing).
4. Target Android 16 (compiled against SDK 37): compileSdk 37, targetSdk 36, minSdk 24 (keep core library desugaring enabled for `java.time.*`; minSdk 26 removes the need for desugaring if targeting Android 8.0+ only).
5. Apply WindowInsetsCompat padding to top app bars, bottom navigation bars, and docked telemetry bars for targetSdk 36 edge-to-edge rendering.
6. Keep RunTime local-first and offline-friendly throughout the alpha development cycle: ZERO cloud backend, ZERO login, ZERO Firebase/Supabase, ZERO analytics or third-party telemetry SDKs. All data lives locally in Room SQLite + local SharedPreferences + user-triggered local SAF exports (.zip / CSV / JSON / TXT).
7. Theme scope for Alpha: Implement ONLY the default "RunTime Sage" Material You 3 Expressive theme (Light, Dark using Pitch Black #1D1A05, and System follow). Do NOT implement extra color palette overlays (Ocean, Plum, Terracotta, Graphite, Device Material You) until the UI phase defined in `versioning_instructions.md`.

## app/build.gradle TARGET CONFIGURATION (keep the AGP plugin version generated by Android Studio)

> GRADLE DSL NOTE: This project's Gradle scripts are **Kotlin DSL** (`app/build.gradle.kts`, `settings.gradle.kts`, `build.gradle.kts`). The snippet below is the Kotlin DSL equivalent of the target configuration. ALL application code stays **pure Java + XML** — no Kotlin source files are added anywhere in `app/src/`.
>
> VERSION NOTE: The version values in this reference snippet represent the original `v0.1.0-alpha` baseline only. For active development or later builds, use the exact `versionName` and `versionCode` specified by `versioning_instructions.md`. Do not copy the baseline values blindly.

```kotlin
android {
    namespace = "com.titandev.runtime"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.titandev.runtime"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0-alpha"

        javaCompileOptions {
            annotationProcessorOptions {
                arguments += mapOf("room.schemaLocation" to "$projectDir/schemas")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.2")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.11.1")
    implementation("androidx.lifecycle:lifecycle-livedata:2.11.1")

    implementation("androidx.room:room-runtime:2.8.5")
    annotationProcessor("androidx.room:room-compiler:2.8.5")

    implementation("com.google.android.gms:play-services-location:21.4.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("com.google.code.gson:gson:2.15.0")

    // Optional future dependency; add only when a separately approved feature requires it:
    // implementation("com.google.ai.edge.litert:litert:2.4.2")

    testImplementation("junit:junit:4.13.2")
}
```

## DOMAIN MODEL RULES

1. Decouple Operator from Service Class:
   - Operator enum: KSRTC, PRIVATE, OTHER
   - ServiceClass enum (exact 6 required types):
     * ORD  = Ordinary (stops at all passing stops; cruise factor 0.62, default dwell 25s)
     * FSLS = Fare Stage Limited Stop (stops at main/fare-stage stops; cruise factor 0.72, dwell 45s)
     * LS   = Limited Stop (skips minor stops; cruise factor 0.75, dwell 40s)
     * FP   = Fast Passenger (major/key stops only; cruise factor 0.82, dwell 90s on stands)
     * TT   = Town to Town (hub-to-hub brisk service; cruise factor 0.78, dwell 30s)
     * SF   = Super Fast (express stands only; cruise factor 0.88, dwell 120s on hubs)
2. Stop Classification & Codes:
   - StopType enum: STAND (major bus stand / depot), MAJOR_HUB (main junction/town), PASSING_STOP (normal stop).
   - Stand codes: STAND and MAJOR_HUB nodes have an optional editable `stopCode` (e.g., "AWY", "KDLM", "PBVR", "NPR"). PASSING_STOP nodes keep `stopCode = null` and ALWAYS render their full name.
   - Compact cards/headers/summaries use codes when available ("AWY -> KDLM"); timeline rows show full names (with a subtle code tag for stands only).
3. Offline-First Design Tokens (source of truth: `/design_ref/stitch_system_architecture_ui_designer/runtime_design_system.md`):
   - Light: surface #F7F6EE, surfaceContainerLow #F3F1E7, surfaceContainer #EFECE0, surfaceContainerHigh #E6E2D3, primary #386626 (onPrimary #FFFFFF), primaryContainer #7FB069 (onPrimaryContainer #1D1A05), secondaryContainer #FFFBBD (onSecondaryContainer #1D1A05), warning #E6AA68 (onWarning #1D1A05), error #CA3C25 (onError #FFFFFF), alertSurface #FBE9E5, onAlertSurface #1D1A05, outlineVariant #E1DEC9, trackMuted #D9D4C3, onSurface #1D1A05, onSurfaceVariant #524E34.
   - Dark: surface #1D1A05 (Pitch Black), surfaceContainerLow #24210B, surfaceContainer #2C2810, surfaceContainerHigh #363218, primary #7FB069 (onPrimary #1D1A05), primaryContainer #386626 (onPrimaryContainer #FFFFFF), secondaryContainer #3E3B16 (onSecondaryContainer #FFFBBD), warning #E6AA68 (onWarning #1D1A05), error #CA3C25 (onError #FFFFFF), alertSurface #3B1A12, onAlertSurface #F2F0E2, outlineVariant #363218, trackMuted #363218, onSurface #F2F0E2, onSurfaceVariant #B5B091.
   - Fonts bundled offline in `res/font/`: DM Sans (400, 500) + IBM Plex Sans (400, 500, `fontFeatureSettings="tnum"` for all numeric times, speeds, durations, distances, and codes).
   - Strict Material You 3 Expressive radii: tag 10dp, control-sm 14dp, control/button/input 16dp, card 22dp, card-featured 26dp, dialog 24dp, bottom sheet top 28dp, chip/avatar circular.
   - Anti-AI-slop rules: ZERO gradients, ZERO glowing shadows, ZERO emojis, ZERO ALL-CAPS tracked labels, sentence case everywhere, max font weight 500, one primary CTA per screen/section, single uniform Material Symbols Rounded vector drawable set.

## RunTime — Core Functionality Audit & OpenCode Fix Prompts

Repository: [https://github.com/binjojoy/RunTime](https://github.com/binjojoy/RunTime)

Reference materials:

- `runtime_version_0.2.pdf` — original missing-functions checklist (reference/checkpoint only).
- `not_fixed.md` — root checkpoint register of non-UI gaps and missing functions; reference/tracking only.
- `runtime_final_1.zip` — UI designs, screen specifications, design system and interaction states.
- `AGENTS.md` and `.agents/rules/java-xml-guard.md` — existing project implementation constraints.

### Important implementation rules

1. The current priority is core functionality, data integrity, application logic, route accuracy, tracking reliability and feature completeness.
2. Do not redesign the application UI during the core-functionality phase. Do not change layouts, typography, colours, spacing, card shapes, visual hierarchy, navigation styling, animations or other visual details during this phase. Functional navigation changes are allowed when required by an assigned fix (for example, correcting a destination, route or user flow), but retain the existing visual treatment. The UI/UX redesign is deferred until `0.4.0-alpha` as specified in `versioning_instructions.md`.
3. Existing XML layouts and ViewBinding must be retained. Add only the minimum functional wiring, controls or data exposure needed to make the current implementation work.
4. Use Java 17, Android XML Views and ViewBinding. Do not add Kotlin source files, Jetpack Compose, WebViews, or a different UI framework.
5. Follow the existing Gradle and Room constraints. Keep Room 2.8.5 with `annotationProcessor`, and preserve the project's Android SDK configuration.
6. Keep RunTime local-first and offline-friendly. Do not add a cloud backend, account system, Firebase, Supabase, analytics SDK or third-party telemetry service.
7. Never hardcode the example routes, stops, buses, timestamps, speed values or journey statistics shown in the design ZIP. They are sample data for understanding the intended behaviour, not real application data.
8. The app must continue to start with an empty database. Do not add sample routes or journeys to first-run database initialisation.
9. Preserve existing user data. Any Room schema changes must have proper, non-destructive migrations. Never use destructive migration as a shortcut.
10. Keep the six existing service classes and their documented semantics. Keep operator and service class as separate concepts. Preserve the stop-code rule: only stands and major hubs can have codes; passing stops must have `stopCode = null`.
11. Do not silently treat a failed network request as a successful result containing no data. Distinguish network failure, no results, invalid data and successful responses.
12. Do not invent actual bus schedules or live traffic information. Display an estimate, learned pattern or unavailable state according to the evidence available.
13. Keep the existing RunTime Sage theme scope: Light, Dark and System. Do not add the extra palette options shown in some design exploration files because this project defers them to the UI phase.
14. Before changing a subsystem, inspect its existing implementation and callers. Avoid duplicating existing functionality or replacing working components unnecessarily.
15. After each prompt, report the files changed, migrations added, tests written and executed, actual build/test results, and any remaining limitations. The agent runs the build and unit-test commands and fixes any failures; the developer only performs manual on-device app testing, runs `.\gradlew.bat` once and gives the green flag.
16. Follow the mandatory device, local mock server and changelog verification workflow below for every fix instruction and milestone. The agent supplies the manual verification checklist; the developer performs and records the verification.
17. Maintain root `not_fixed.md` as a checkpoint register after every fix. Review it against the current build before finishing: add any non-UI issues the current build still does not fix under `## Not fixed`, and move any item actually fixed and verified by the current build under `## Fixed` in the same file with a brief note. Treat `not_fixed.md` and `runtime_version_0.2.pdf` as information-gathering and checkpoint files only; never implement items from either file unless the user explicitly assigns them in a fix instruction.
18. After every fix prompt, tell the user in plain, non-technical terms:
    - what was fixed or added by the current build
    - what is still not fixed or newly discovered, including any new `Not fixed` entries added to `not_fixed.md`
    Keep this summary concise and separate from technical implementation details.
19. The agent commits, pushes, tags and publishes releases as instructed by the user and this file. Before moving to the next fix, check `git status` and commit/push any uncommitted previous work first. After all fix work is finished, report to the developer and wait for their `.\gradlew.bat` run and green flag; then the agent handles the commit/push and any milestone version bump, release APK, tag and GitHub Release. A developer message of "commit" means run that whole commit → push → release sequence, not just `git commit`.

## DEVICE, LOCAL MOCK SERVER & CHANGELOG VERIFICATION

The agent runs the Gradle build/tests and prepares/installs APKs as needed. Manual on-device app testing is performed by the developer, who reports the results. The agent completes code changes, tells the developer all work is finished, and waits for the developer to run `.\gradlew.bat` once and give the green flag before committing, pushing or releasing.

1. Complete every requested code change, then run `.\gradlew.bat assembleDebug` and `.\gradlew.bat testDebugUnitTest` yourself and fix any failures; report the actual results. The developer may also run them when testing manually.
2. If exercising OSM/network flows on a device, use the temporary PC-local mock OSM server from `tools/local_osm_mock_server.py` (see `tools/LOCAL_MOCK_TESTING.md`), expose it with `adb reverse tcp:8080 tcp:8080`, and install the debug APK built with `-PruntimeLocalOsmBaseUrl=http://127.0.0.1:8080 --no-configuration-cache`. Restore the normal debug APK and remove the reverse rule after mocked testing unless explicitly asked otherwise.
3. The developer installs/launches the APK on the phone and verifies every item in the changelog/acceptance criteria manually — not just by compilation. Exercise actual location/GPS behavior whenever able; otherwise use the local mock server, mock-location tools, or clearly state which checks require real travel/manual testing. The agent must not claim device-test results that were not reported by the developer.
4. Inspect evidence for device tests where available: live phone logs (`adb logcat`), local server request logs, app UI state/screenshots, and Room DB contents/schema. Confirm existing user data is preserved and migrations remain non-destructive.
5. Do not leave synthetic/mock test data in the user's real app database. Clean up after testing.
6. Your final report should include: short summary of what is fixed/not fixed, files changed, migrations added, build/unit-test results, device verification performed (if any), unverified items with reasons, and remaining manual steps/limitations.
7. Update `not_fixed.md` after every fix before finishing: keep unresolved items under `Not fixed`, add newly discovered gaps, move verified fixed items under `Fixed` with a short note.
8. Once testing is complete and the fix is approved, the developer gives the green flag (after running `.\gradlew.bat` once); the agent then commits and pushes, and when the milestone is ready bumps the version, builds the release APK, creates the tag and publishes the GitHub Release per `versioning_instructions.md`.

## VERIFICATION GATE

At the end of every prompt or milestone, the agent completes code changes, runs `.\gradlew.bat assembleDebug` and `.\gradlew.bat testDebugUnitTest`, fixes any failures, and reports actual results. The agent never claims device/phone results that the developer did not report. The developer performs manual app testing and reports results. The agent summarizes in non-technical terms what was fixed and what remains not fixed/newly discovered, then lists changed files, migrations added, tests authored, actual build/test results, any unverified items with reasons, and manual test steps, and waits for the developer's `.\gradlew.bat` run and green flag. After the green flag, the agent commits/pushes and performs the applicable version bump, release APK build, tag and GitHub Release.
