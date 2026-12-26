# RunTime — UI Implementation Plan (0.4.0-alpha)

Created by UI-00 setup. This plan tracks the approved UI phase only; implementation prompts start with UI-01.

## Checked baseline (UI-00 setup)

- Branch: `main` (matches `origin/main`; working tree clean at setup)
- HEAD: `0c82bbac6dce2801ae2e09721574a35745528c02` — "Fix 21: synchronize partial-journey alighting edits, version 0.3.10-alpha"
- Version: `0.3.10-alpha`, `versionCode 18`
- Room schema: `8` (`AppDatabase` version 8; exported `1.json`–`8.json`)
- Latest tag/release checked: `v0.3.10-alpha` (published 2026-12-24 as prerelease; debug APK `RunTime-v0.3.10-alpha-debug.apk`, versionCode 18, based on `0c82bba`)
- Always re-check the current branch/HEAD, `app/build.gradle.kts`, exported Room schemas and latest release/tag before relying on this snapshot or assigning a version code. Proposed UI milestone code is `19`, but check the last distributed APK first.

## Design source (authoritative)

- Path: `design_ref/final/final_ui/` (already extracted; no extra nested `stitch_system_architecture_ui_designer/` wrapper; local gitignored reference, never shipped).
- Inventory: **30 screen folders**, each with non-empty `code.html` and `screen.png` (60 files). Root reference files: `runtime_design_system.md` plus **9** supporting `.txt` prompt files (10 root-level reference files total).
- Design authority order:
  1. `design_ref/final/final_ui/<screen>/code.html` — exact structure, geometry, text styles, spacing, colors, states, icons and motion.
  2. Matching `screen.png` — visual verification of the rendered page.
  3. `design_ref/final/final_ui/runtime_design_system.md` — global tokens and shared component rules.
  4. Flowchart and state screens — navigation, conditional states and edge-case coverage.
  5. Older standalone `.txt` prompt descriptions — supporting intent only; never override final HTML/screenshot.
- `/design_ref/stitch_system_architecture_ui_designer/` is legacy and not current visual authority.
- Do not edit design source files.

### Screen inventory (30)

| # | Folder | Page title | Primary UI prompt |
|---:|---|---|---|
| 1 | `add_bus_transport_info` | Add bus | UI-09 |
| 2 | `add_edit_route` | Add route | UI-08 |
| 3 | `add_route_live_boarding` | Routes | UI-07 |
| 4 | `appearance_theme` | Appearance | UI-11 |
| 5 | `bus_compass_bearing` | Direction & compass | UI-03 |
| 6 | `consent_local_data` | Privacy & Terms Consent | UI-12 |
| 7 | `contextual_prompts_bottom_sheets` | Feedback & Prompt Library | UI-03 / UI-13 |
| 8 | `developer_options` | Developer Diagnostics | UI-11 |
| 9 | `home_dark_mode` | Home (Dark Mode) | UI-04 |
| 10 | `home_first_use` | Home (First Use) | UI-04 |
| 11 | `home_light` | Home | UI-04 |
| 12 | `journey_history` | Journey History | UI-10 |
| 13 | `journey_summary_detail` | Journey Summary | UI-10 |
| 14 | `live_route_timeline_dark_mode` | Live Route Timeline (Dark Mode) | UI-02 |
| 15 | `live_route_timeline_light` | Live Route Timeline | UI-02 |
| 16 | `live_tracking_edge_cases` | Live Tracking States | UI-02 / UI-13 |
| 17 | `live_tracking_notification` | Android Notification Preview | UI-13 |
| 18 | `location_permissions_gps` | Location Permissions & GPS | UI-13 |
| 19 | `not_found_empty_states` | Empty, Permission & Not-Found States | UI-13 |
| 20 | `offline_connection_states` | Loading, Offline & Validation States | UI-13 |
| 21 | `privacy_policy` | Privacy Policy | UI-12 |
| 22 | `profile` | Local Profile | UI-11 |
| 23 | `runtime_interactive_prototype` | RunTime — Interactive Prototype | Cross-cutting reference (not a shipping screen) |
| 24 | `runtime_screen_condition_flowchart` | RunTime — Screen & Condition Flowchart | Cross-cutting reference |
| 25 | `runtime_splash` | RunTime — Splash | UI-12 |
| 26 | `search` | Search | UI-05 |
| 27 | `search_results_available_buses` | Available buses | UI-06 |
| 28 | `settings` | Settings | UI-11 |
| 29 | `terms_and_conditions` | Terms and Conditions | UI-12 |
| 30 | `welcome_to_runtime` | Welcome to RunTime | UI-12 |

## Prompt sequence & status

| Prompt | Scope | Design references | Status |
|---|---|---|---|
| UI-00 | Setup, repository instructions & design source registration (docs only) | this plan, `AGENTS.md`, design source registration | Completed (setup only; no product screens) |
| UI-01 | Shared bars: top app bars, bottom navigation (Home/History/Routes), docked telemetry bar, edge-to-edge insets, shared tokens/typography/icons | `runtime_design_system.md`, bars in `live_route_timeline_*`, `home_*`, `add_route_live_boarding` | Completed — implemented, developer-approved and committed |
| UI-02 | Live timeline | `live_route_timeline_light`, `live_route_timeline_dark_mode`, `live_tracking_edge_cases` | Not started |
| UI-03 | Compass / alerts | `bus_compass_bearing`, `contextual_prompts_bottom_sheets` | Not started |
| UI-04 | Home | `home_light`, `home_dark_mode`, `home_first_use` | Not started |
| UI-05 | Search | `search` | Not started |
| UI-06 | Search Results ("Available buses") | `search_results_available_buses` | Not started |
| UI-07 | Routes | `add_route_live_boarding` | Not started |
| UI-08 | Add/Edit Route | `add_edit_route` | Not started |
| UI-09 | Add/Manage Bus | `add_bus_transport_info` | Not started |
| UI-10 | Secondary — History & journey detail | `journey_history`, `journey_summary_detail` | Not started |
| UI-11 | Secondary — Profile, Settings, Appearance, Developer diagnostics | `profile`, `settings`, `appearance_theme`, `developer_options` | Not started |
| UI-12 | Secondary — Splash, Welcome, Consent, Privacy policy, Terms | `runtime_splash`, `welcome_to_runtime`, `consent_local_data`, `privacy_policy`, `terms_and_conditions` | Not started |
| UI-13 | Secondary — Permissions/GPS, notifications, offline/empty/error states, prompt sheets | `location_permissions_gps`, `offline_connection_states`, `not_found_empty_states`, `live_tracking_notification`, `contextual_prompts_bottom_sheets`, `live_tracking_edge_cases` | Not started |
| UI-14 | Final QA & visual review across all 30 references | all screens + `runtime_screen_condition_flowchart`, `runtime_interactive_prototype` | Not started |

*UI-00 is the setup task. UI-01 is implemented, developer-approved and committed; all later product prompts remain "Not started".*

## UI-01 implementation notes (completed; developer-approved)

- **Top bars:** Added reusable `view_top_bar_brand` (26dp bus mark, `RunTime` headline-lg, 48dp circular `surfaceContainer` Profile action), `view_top_bar_root` (headline-lg title + optional 4dp-spaced subtitle), `view_top_bar_back` (48dp back target with `-ml-sm`, headline-md title, optional right action), `view_top_bar_live_timeline` (title-lg, `NumSm` bus picker with `expand_more`, 48dp `more_vert` overflow) and `view_top_bar_compass` (title-lg, `NumSm` subtitle and contextual action slot; no prototype preview selector). Wired into Home, History, Routes, Settings, Developer diagnostics, Add/Edit route and Live Timeline.
- **Bottom navigation:** Replaced the legacy menu-based navigation with `view_bottom_nav` containing exactly **Home**, **History** and **Routes** (`nav_home`, `nav_history`, `nav_routes`). Add route remains a contextual Routes/Home action. Selection is preserved in `MainActivity` across secondary flows (`showHistoryTab()` switches to History); selected destinations use the filled Material Symbols variant, primary icon/label color and rounded primaryContainer pill (30% light / 40% dark). Legacy unused `bottom_nav_menu.xml` was removed.
- **Icons:** Generated canonical Material Symbols Rounded outlined (`wght 300`, `FILL 0`) and filled (`wght 400`, `FILL 1`) vectors for all **112** final-HTML icon names (including `arrow_downward`, `arrow_upward`, `departure_board`, `summarize` and `expand_less`), plus bespoke vectors for the Home bus mark, splash mark, compass dial/needle/center dot and speed gauge. Mapping documented in `ICON_RESOURCE_MAP.md`; obsolete approximate drawables were removed. Every layout icon usage declares an explicit tint.
- **Tokens & insets:** Added RunTime Sage `rt_error_text`, `rt_bottom_nav_pill` and `rt_nav_bar_background` light/dark tokens and navigation selector/pill/Profile action drawables. Applied `WindowInsetsCompat` system-bar padding to the main fragment host, bottom navigation, Live Timeline root/top bar/bottom telemetry bar, Add/Edit route, Settings host and Developer diagnostics without removing base padding.
- **History header:** History now computes its real `N trips · X on time · Y delayed` (or `0 trips logged`) `NumSm` header summary from Room trip rows rather than a static subtitle.
- **Scope note:** UI-01 covers the shared bars, bottom navigation, icon/vector system, shared tokens and edge-to-edge insets. The existing Live Timeline inline chips row remains temporarily; the full Live Timeline body, chips and docked telemetry-bar redesign belong to UI-02/UI-03 per the prompt sequence and are still tracked under `Not fixed` in `not_fixed.md`. The Compass header's contextual action slot stays hidden until UI-03 wires the compass screen. No Room schema change or migration was required (schema remains 8); version stays `0.3.10-alpha` / `versionCode 18` pending milestone completion.
- **Appearance & launch fixes (developer feedback):** Fresh launch now directly loads `HomeFragment` when there is no saved instance state instead of calling `selectTab(nav_home)` whose changed-tab guard skipped the load; saved-state tab restore and `showHistoryTab()` are unchanged. Checked authoritative header tokens (`headline-lg` 22px/28px/500/-0.4px, `headline-md` 20px/26px/500/-0.3px, `title-lg` 18px/24px/500/-0.2px) and final screenshots (DM Sans Medium matches design pixel coverage), then added explicit `android:textStyle=normal` to all `TextAppearance.RunTime.*` styles so no synthetic bolding can apply; compiled APK styles confirm normal style while font family remains DM Sans Medium 500.
- **Verification:** Agent ran `.\gradlew.bat assembleDebug` (success) and `.\gradlew.bat testDebugUnitTest` (**345 tests, 0 failures/errors/skipped**, including 6 `SharedBarsResourceTest` cases). The agent did not independently perform on-device/light-dark visual testing; the developer reported the fresh-launch and header-weight issues, tested the fixes and gave the green flag ("all cool, commit").

## Existing modules to reuse

Do not create parallel data models, storage or tracking engines. Extend these existing pieces if a screen needs data exposure:

- **App shell & navigation:** `MainActivity`, `HomeFragment`/`RouteAdapter`, `HistoryFragment`/`TripHistoryAdapter`, `RoutesFragment`/`RouteBusesAdapter`/`RouteBusesBottomSheet`/`RouteScheduleFormatter`, `TimelineActivity`/`TimelineViewModel`/`TimelineStopAdapter`/`TimelineStopVisibility`, `SettingsActivity`/`SettingsFragment`, `DiagnosticsActivity`, `AddCorridorActivity`, `AddBusBottomSheet`, `PlaceCandidateAdapter`, `SavedRouteSeedPreviewAdapter`, `CorridorStopPreviewAdapter`, `TripDetailBottomSheet`, `StopTimeEditBottomSheet`, `SpeedProfileView`, `HistoryFormats`, `RouteScheduleFormatter`.
- **Persistence & repositories:** `AppDatabase` (Room 2.8.5, schema 8), `AppPreferences`, `CorridorSaveRepository`, `BusRouteRepository`, `TripHistoryRepository`, `StopTimeEditRepository`, `RouteUsageGuard`, `StoredRouteCorridor`, `SavedRouteSeed`, `TripExportRepository`/`TripExportFormatter`/`TripExportFormat`, and existing DAOs/entities.
- **Domain & tracking:** `Operator`, `ServiceClass`/`ServiceClassProfile`, `StopType`/`StopCodeRules`, `EtaPredictionEngine`/`LiveEtaProjection`/`ScheduleEvidence`, `TripAnalytics`/`TripArrivalStatus`/`StopTimeEditRules`, `RouteDiscovery`/`RouteMatcher`/`RouteSnapper`/`GeoMath`, `TrackingSessionStore`/`TrackingRecoveryStore`/`TrackingRecoveryPolicy`/`PendingStopRecoveryPolicy`/`LiveTrackingService`/`TrackingNotificationModel`/`GpsSimulationEngine`/`TrafficAndHaltAnalyzer`, `JourneyDetectionManager`, permission helpers (`TrackingPermissionPolicy`, `OemGuidanceProfile`, `SettingsHandoff*`).
- **Currently existing layouts:** `activity_main`, `activity_timeline`, `activity_add_corridor`, `activity_settings`, `activity_diagnostics`, `fragment_home`, `fragment_history`, `fragment_routes`, `fragment_settings`, shared `view_top_bar_*`/`view_bottom_nav`, timeline/history/route/corridor item layouts, bottom sheets, dialogs; menu `timeline_overflow_menu`.

## Architecture & data-integrity constraints

- Pure Java 17 + Android XML Views + ViewBinding. No Kotlin source, Jetpack Compose or WebView; final HTML/JS is reference only and must never be shipped.
- Room 2.8.5 with `annotationProcessor`; current schema 8. Any unavoidable schema change needs a new non-destructive migration, exported schema, preserved user data, and migration tests. Never destructive migration.
- compileSdk 37, targetSdk 36, minSdk 24, core library desugaring enabled; apply `WindowInsetsCompat` edge-to-edge padding to top app bars, bottom nav and docked telemetry bars.
- Local-first: zero cloud backend, login, Firebase/Supabase, analytics or third-party telemetry SDK; local Room/SharedPreferences/SAF only.
- App starts completely empty (0 routes, 0 buses, 0 journeys); opt-in `saved_routes.json` catalogue is not a first-launch seed and unresolved coordinates stay unresolved.
- Preserve stop-code rules (STAND/MAJOR_HUB may have `stopCode`; PASSING_STOP always `null`), six service-class semantics and protected ETA baseline, operator/service-class separation, synthetic-trip exclusion, route-deletion history protection, pending alighting recovery, partial-journey rules and Fix #21 behavior.
- Keep RunTime Sage theme scope Light/Dark/System only; use DM Sans + IBM Plex Sans tabular numerals, Material Symbols Rounded vectors, specified radii and motion. Neutral subtle shadows allowed only where final design specifies; no colored glows, gradients, blurred blobs, decorative icon tiles, fake badges or nested cards.
- Keep three bottom-nav destinations Home, History, Routes; "Add route" is a Routes action, not a bottom-nav destination. Keep "Available buses"/"Next bus" labels and truthful schedule wording such as "Usually departs at {time}" (no verified timetable or live vehicle feed claim). Keep Profile and Compass in scope.
- Never hardcode design sample routes/stops/buses/dates/times/speeds/counts/metrics; use live data and `BuildConfig.VERSION_NAME` for displayed version.
- Never expose Stitch `State preview`, `Preview state`, offline-toggle or diagnostic selector controls as product controls; implement real states through app state/settings/diagnostics/tests.
- Keep the developer's permanent execution workflow: agent implements + builds/tests; developer runs on device and `.\gradlew.bat`, reports results and gives green flag; only then commit/push and, at milestone completion, release. Any prompt asking to change this must be confirmed with the developer first.

## Verification requirements

- After each UI prompt: run `.\gradlew.bat assembleDebug` and `.\gradlew.bat testDebugUnitTest` (focused compile/tests during subtasks as appropriate), fix all failures, and report actual results. Run `assembleDebugAndroidTest`/relevant instrumentation where useful; connected device runs are developer-reported or agent-observed only when actually run.
- Add/update unit tests for UI logic, formatters, visibility/state helpers and data exposure; maintain the existing 339-test baseline (345 tests after UI-01) and add regression coverage for changed behavior.
- Provide the developer a concise manual checklist per prompt: light/dark visual comparison against matching `code.html` + `runtime_design_system.md` (authoritative implementation source) and `screen.png` (visual cross-check), edge-to-edge/system bars, all states/empty/offline/error, navigation, touch targets, no dummy data, data persistence and non-destructive migration behavior where affected. Agent must inspect the design `code.html`/design-system files directly before making UI changes, not rely on screenshots alone. OSM/network flows use `tools/local_osm_mock_server.py` / `tools/LOCAL_MOCK_TESTING.md` when applicable.
- Inspect evidence where available (`adb logcat`, screenshots, local server logs, Room DB/schema) without leaving synthetic data in the real app DB.
- Update `not_fixed.md` after each prompt (UI gaps under `Not fixed`, verified fixes under `Fixed`, never erase pending pre-UI verification items) and `UI_IMPLEMENTATION_PLAN.md` status when relevant.
- Keep version `0.3.10-alpha` / `versionCode 18` during incremental UI prompts (or whatever current baseline is at that time). Only close `0.4.0-alpha` after all assigned UI prompts are implemented, tested, visually reviewed and developer-approved; re-check last distributed APK before using proposed versionCode 19. All releases remain `-alpha` until Beta/Stable gates are met and developer authorizes.

## No copied sample data

No route names, stop names, bus names/numbers, timestamps, dates, speeds, counts, trip statistics or version labels from `design_ref/final/final_ui/` may be copied into app code, XML/resources, first-launch database or product tests as real data. Tests may use clearly synthetic fixtures scoped to tests; the app itself starts empty and renders only Room/preferences/session data.
