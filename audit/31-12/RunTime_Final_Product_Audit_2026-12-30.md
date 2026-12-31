# RunTime — Final Product Audit
**Audit date:** 30 December 2026  
**Repository:** `binjojoy/RunTime`, branch `main`  
**Reviewed commit:** `b399fa73ba5f155df184eaeb912bfd3d7b350a00` — `UI-15: final UI integration QA and release 0.4.0-alpha`  
**Release:** `v0.4.0-alpha` · `versionCode 19` · Room schema `8`  
**Design source:** uploaded `final(2).zip` (30 Stitch screen folders)

## Executive assessment

RunTime has now reached a substantial, coherent native implementation of the approved Stitch design. The current repository contains the complete 30-screen design scope, Java/XML implementations for the major product flows, reusable visual resources, local persistence, and a sizeable test suite. I did not find evidence that a broad UI rewrite or replacement of the architecture is warranted.

The design-system comparison is positive: the shared spacing scale, corner radii, type families and type tokens, light/dark palette, animation timing, and icon resources agree with the supplied design-system reference. The current UI implementation also has a resource map for its Material Symbols Rounded icon set. I found no missing screen assets in the ZIP and no evidence that the app ships a WebView/Compose/Kotlin UI.

There are, however, several concrete product issues and important verification gaps. The clearest source-level issues are the Home location/privacy mismatch, unsaved Add/Edit Route draft state, and automatic-journey-detection registration errors being logged without being surfaced to the user. There are also known route-coordinate gaps, an unbounded telemetry store, out-of-date entries in `not_fixed.md`, and no hosted CI workflow in the repository tree.

**Do not interpret this as a clean production sign-off.** The `0.4.0-alpha` release notes report 530 passing unit tests and successful build tasks, but connected instrumentation was not run in that release pass and no complete device/hardware verification was reported. The published APK is explicitly a debug APK. I did not run Gradle, install the APK, execute a device test, or query live OSM services during this audit.

---

## 1. Repository and release baseline

| Item | Verified state |
|---|---|
| Branch | `main` |
| HEAD | `b399fa73ba5f155df184eaeb912bfd3d7b350a00` |
| Version | `0.4.0-alpha` |
| Android `versionCode` | `19` |
| Room schema | `8` |
| Latest release/tag | `v0.4.0-alpha` |
| Published artifact | `RunTime-v0.4.0-alpha-debug.apk` |
| Release asset SHA-256 | `62C18D91A7ED0EB2C5AC61348E76A3DA6357FE5FA99BF59E5A35EBC77325D916` |
| Reported unit tests | 530 tests, 80 suites, 0 failures/errors/skipped |
| Instrumentation | `assembleDebugAndroidTest` compiled; connected tests were not run in that release pass |
| Production signing | Not configured/evidenced; release is a debug APK |
| CI workflow | No `.github/` paths found in the current repository tree |

The current Gradle file confirms Java 17, XML Views/ViewBinding, minSdk 24, targetSdk 36, compileSdk 37, Room 2.8.5 using `annotationProcessor`, and core-library desugaring. These are consistent with the active agent instructions.

Sources: [current commit](https://github.com/binjojoy/RunTime/commit/b399fa73ba5f155df184eaeb912bfd3d7b350a00), [v0.4.0-alpha release](https://github.com/binjojoy/RunTime/releases/tag/v0.4.0-alpha), [AGENTS.md](https://github.com/binjojoy/RunTime/blob/main/AGENTS.md), [versioning instructions](https://github.com/binjojoy/RunTime/blob/main/versioning_instructions.md).

## 2. Final Stitch ZIP and UI fidelity

### 2.1 Design source completeness

The uploaded ZIP contains 101 entries:
- 30 screen folders.
- Each screen folder has one `code.html` and one `screen.png`.
- One `runtime_design_system.md`.
- Nine supporting text prompt/reference files.
- The flowchart and interactive prototype are references, not shipping application screens.

The 30 screen folders are present. The HTML and screenshot pairs are therefore available for a complete visual comparison. The design screenshots use more than one reference viewport width/height (notably 390dp and 412dp variants), so checking only one emulator size is insufficient.

### 2.2 Shared design tokens compared with Android resources

The following global values agree with the supplied design-system reference and current Android resources:

| Token group | Stitch design | Android implementation | Result |
|---|---|---|---|
| Spacing | 4, 8, 12, 16, 24, 32, 48 px | `rt_space_xs` through `rt_space_3xl`: 4, 8, 12, 16, 24, 32, 48 dp | Match |
| Screen gutter | 16 px | `rt_screen_gutter`: 16 dp | Match |
| Minimum touch target | 48 px | `rt_touch_target_min`: 48 dp | Match |
| Button height | 48 px | `rt_button_height`: 48 dp | Match |
| Tag/control/card/dialog/sheet radii | 10/14/16/22/24/26/28 px by component | `rt_radius_*`: same values | Match |
| UI fonts | DM Sans 400/500 | Bundled `dm_sans_regular` / `dm_sans_medium` | Match |
| Numeric fonts | IBM Plex Sans 400/500 with tabular numerals | Bundled `ibm_plex_sans_regular` / `ibm_plex_sans_medium`, `tnum` | Match |
| Type scale | Display 32/38; headline 22/28 and 20/26; title 18/24, 16/22, 15/20; body 14/20 and 13/18; labels 14/20, 12/16, 12/14; numeric 18/24, 14/20, 12/16 | `type.xml` and `RunTimeTypography` use matching family/size/line-height/letter spacing | Match at token level |
| Light palette | RunTime Sage light tokens | `values/colors.xml` | Match |
| Dark palette | RunTime Sage dark tokens | `values-night/colors.xml` | Match |
| Motion | 140 ms state; 320 ms enter; 220 ms exit; shared easing | Implemented in key Timeline, compass, alert, switch and sheet components | Match at documented component level |
| Icons | Material Symbols Rounded, outlined/filled variants | Vector drawables plus `ICON_RESOURCE_MAP.md` | Resource coverage found |

The resource map documents 112 final-HTML icon names, and matching drawable assets exist in the repository. The app bundles the fonts locally, so it does not depend on a runtime Google Fonts request.

Relevant files:
- `design_ref/final/final_ui/runtime_design_system.md`
- `app/src/main/res/values/dimens.xml`
- `app/src/main/res/values/type.xml`
- `app/src/main/res/values/colors.xml`
- `app/src/main/res/values-night/colors.xml`
- `app/src/main/java/com/titandev/runtime/ui/RunTimeTypography.java`
- `ICON_RESOURCE_MAP.md`

### 2.3 What is and is not proven visually

**Proven by source comparison:** the core shared tokens, font assets, icon resource presence and global colors/radii/spacing match the approved system. The implementation plan and UI-15 release notes also document substantial per-screen matching work.

**Not proven by this audit:** exact rendered pixel equality for every view on a real Android device. The reference screenshots are present, but the repository does not provide a current set of runtime screenshots for the same screens, density, Android version, font scale, and theme. XML dimensions alone cannot prove runtime text baselines, Android font rendering, dynamic row height, clipping, keyboard behavior or system-bar inset behavior. UI-15’s resource tests are not a pixel-diff test.

Therefore, I found **no global design-token mismatch that justifies redesign**, but an actual rendered screenshot comparison is still a required release verification task. The detailed visual prompt in the companion file instructs OpenCode to compare all 30 screens and change only evidenced deviations.

## 3. Concrete source-level findings

### P1 — Home location purpose, schedule behavior and privacy copy do not agree

**Evidence**
- `HomeFragment.isLocationReady()` treats either coarse or precise permission plus enabled device location as “ready”.
- `HomeFragment.refreshLocationState()` calls `updateLocationLabelFromGeocoder()`.
- `getBestLastKnownLocation()` selects the latest GPS/network/passive last-known location by timestamp, but does not check age or accuracy.
- `updateLocationLabelFromGeocoder()` reverse-geocodes that last-known point.
- `HomePresentation.ScheduleInput` has no user-location field.
- `HomePresentation.selectSchedule()` selects a saved bus schedule from usual/learned departure evidence, not distance from the current location.
- `scheduleSectionState()` uses `locationReady` to select the empty/location-needed state, even though the schedule-selection method itself does not use location.
- `strings.xml` says foreground location is used “only for nearby schedules”.
- The Privacy Policy says precise foreground location is used only while recording a live trip. That is not consistent with Home's location-label lookup.
- The Privacy Policy also says optional notifications are off by default, but notification permission semantics differ before Android 13, and the detailed notification preference defaults to enabled.

**Impact**
The Home screen currently asks for/uses location for an area label while its copy implies location-based schedule discovery. The schedule card does not perform nearby ranking. A stale last-known point can also display an outdated locality as if current. The privacy notice does not describe all foreground location use or distinguish the Android notification permission from the detailed-notification preference.

**Required correction**
Keep the approved Home layout, but make the behavior and privacy copy truthful. The prompt pack directs the agent to either implement real nearby ranking if that is the intended product behavior, or keep the current location row as an explicitly optional current-area label and remove the false “nearby schedules” dependency. Do not silently request background location. Require a fresh, valid fix before showing a current locality; otherwise show the existing honest unavailable/approximate state. Update Privacy Policy and permission education copy to match actual APIs and platform versions.

### P2 — Add/Edit Route draft state is not saved

`AddCorridorActivity` has no `onSaveInstanceState()` implementation or state-restoration path. Its important transient data lives only in Activity fields, including selected `PlaceCandidate` endpoints, fetched corridor geometry/stops, user-edited stop preview state and pending bus draft. The editor is a network-heavy, multi-step form; configuration recreation or process recreation can restore text fields while losing the selected endpoint objects, fetched corridor and draft bus.

**Impact**
A user can fetch a route, edit/reorder stops or attach a bus, rotate/recreate the Activity, and lose unsaved work. This is particularly frustrating because the full route fetch and stop editing can take time.

**Required correction**
Add a lifecycle-safe draft restoration path. Preserve user-visible work across rotation and, where feasible, process recreation. Store minimal reconstructable state rather than placing a huge geometry payload in the saved-state Bundle. Re-fetch only when necessary, retain the edited stop order and bus draft, prevent duplicate requests/saves, and never write an unsaved draft into the live route tables.

### P2 — Automatic journey suggestions can appear enabled even if Activity Recognition registration fails

`JourneyDetectionManager.setFeatureEnabled(true)` persists the preference and calls `enableDetection()`. The Activity Recognition registration task attaches a failure listener that only logs a warning. There is no result propagated back to the Settings switch, no rollback of the enabled preference on registration failure, and no user-visible unavailable state. `syncOnStartup()` similarly attempts to re-register but does not expose failure.

**Impact**
Settings can say automatic journey suggestions are enabled while Play Services registration has failed and no transition event will arrive. This is a silent feature failure, not just a diagnostic log.

**Required correction**
Make registration completion observable. Persist “enabled” only after successful registration (or use explicit enabled/pending/error state); roll back or show a clear unavailable state on failure; retry safely on startup/resume; do not start location checks unless the feature is registered and permissions remain valid. Keep the feature opt-in and preserve the manual live-tracking flow.

### P2 — Route-seed coordinate gaps are still operationally important

`tools/route_coordinate_review.md` records 430 directional route-stop entries, 420 with selected coordinates and 10 without. The five unresolved stop names occur in both Aluva–Kothamangalam directions:
- Onnam Mile
- Vaidyasala
- Kuruppampady Hospital
- Millupady
- Thangalam

The source report also records approximate or conflicting anchors, including the Vypin outbound route-order/geometry conflict and unverified Panikkaru Padi / Government School Pady pins. The current code correctly keeps unresolved stops unmapped rather than fabricating `0,0` coordinates. That behavior must not be “fixed” by making up coordinates.

**Impact**
Unmapped stops cannot participate in GPS matching, boarding/alighting verification or automatic stop detection. Approximate/conflicting pins can also affect matching and route progress if treated as survey-grade truth.

**Required correction**
Verify each missing point against authoritative map evidence before adding coordinates. Keep `hasCoordinates=false` until the exact point is supported. Add/retain automated assertions and user-facing warnings so no UI, route matcher or tracking code treats unresolved/approximate points as precise.

### P2 — Telemetry storage has no retention or size policy

`trip_telemetry_samples` is stored in Room and can grow as trips accumulate. The DAO exposes insert, read, count and delete-by-trip methods, but there is no documented age/size cap or retention job. These samples support the detailed speed profile; deleting them would make that portion unavailable even when the trip summary and stop logs remain.

**Impact**
A local-first app can gradually grow its private database without a predictable bound, especially with frequent commuting.

**Required correction**
Define a non-destructive policy before adding cleanup. Preserve trips, stop logs, route/bus records and journey analytics. Never silently delete user data. Provide a user-initiated way to remove detailed telemetry only, and make the resulting “speed profile unavailable” state honest. Decide retention defaults only after measuring actual sampling frequency and storage usage.

### P2 — Schedule evidence is historical/local, not live or day-segmented

`ScheduleEvidence` uses user-entered usual departure or a learned typical departure after at least three eligible observations. The learned minute is aggregated across the available qualifying observations; it is not split into weekday/weekend or departure-time cohorts. No official real-time bus timetable exists. This is already documented in `not_fixed.md` and README.

**Impact**
A typical learned time can be a weak fit when the same service runs differently on weekdays, weekends or different commute periods. The UI label “Next bus” is acceptable as a UI section label only when the supporting detail remains explicit, such as “Usually departs at …”. It must never imply a verified live feed.

**Required correction**
Keep the current UI terminology requested by the developer, but ensure the supporting text/source indicates user-entered usual departure or a broad learned pattern. Consider weekday/time-window segmentation only when each bucket has enough data; otherwise fall back to a clearly broad typical pattern or unavailable. Do not invent live availability.

### P2 — Status register contains stale and contradictory statements

`not_fixed.md` still has a heading “not yet implemented” and a checkbox titled “Final UI not yet implemented”, while the same section says UI-01 through UI-13 are implemented and the UI-15 `0.4.0-alpha` release is complete. Its UI-15 verification entry also says “Current version remains `0.3.10-alpha` / versionCode 18”, which is no longer true. Its accepted-limitations section says there is no route-delete UI, but the current `RoutesCardAdapter` exposes a Delete action and `RoutesFragment.confirmDeleteRoute()` calls the guarded repository delete path. Some entries are duplicated across implementation gaps, verification pending and release status.

**Impact**
Future agents can act on stale status and either repeat completed work or skip the actual remaining checks.

**Required correction**
Reconcile `not_fixed.md` against the live source and `v0.4.0-alpha`. Separate source-level unimplemented features, accepted limitations, verification-only items, and historical Fix #1–#21 device checks. Move the route-delete item out of “not implemented”. Keep the UI-00 baseline as an explicitly historical checkpoint, not the current baseline.

### P2 — No hosted CI workflow is present

The current repository tree has no `.github/` directory. The release notes contain host build/test results, but I found no repository Actions workflow that automatically builds and runs unit tests on push/PR.

**Impact**
Regressions can be pushed without a repeatable hosted build/test gate.

**Required correction**
Add a minimal GitHub Actions workflow for the Android build and unit tests, and compile the instrumentation source set. Do not put signing keys or local OSM secrets in the workflow. A hosted workflow without a connected device must not claim connected instrumentation has run.

### Production release gate — Published alpha APK is debug-signed

The published `v0.4.0-alpha` asset is explicitly named `RunTime-v0.4.0-alpha-debug.apk`. `app/build.gradle.kts` contains no production signing configuration. This is acceptable for an alpha test artifact, but it is not a production/beta-signed release.

**Required before Beta/Stable**
Set up a private signing configuration supplied outside Git, build a signed release artifact, verify its certificate/checksum/version/package, and test the exact artifact. Never commit keystores or signing passwords. Do not change the current alpha release merely to satisfy a future gate.

## 4. Important limitations — not automatically bugs

These are product-scope limitations documented by the repository. Keep them explicit in UI and help text:
- No verified live bus timetable or external real-time departures feed.
- No confirmed external live traffic feed; GPS slow-movement estimates are not traffic confirmation.
- GPS movement along a route cannot prove which bus the device is in.
- Activity Recognition suggestions are a separate opt-in heuristic and are not definitive vehicle identity or live-tracking boarding proof.
- Unmapped stops cannot be automatically geospatially detected.
- Dwell defaults are service-class based; learned stop-specific dwell is not implemented.
- Offline use applies to saved route data and the opt-in catalogue; OSM search/route geometry/stop retrieval require network.
- There is no database import/restore workflow; user-triggered trip exports exist.
- Route name rename and unique/fixed stop-code catalogue are not implemented. The current Routes screen does have a guarded route-delete action.

## 5. Verification gaps before Beta

The `v0.4.0-alpha` release records:
- `assembleDebug` passed.
- `testDebugUnitTest` passed: 530 tests / 80 suites.
- `assembleDebugAndroidTest` compiled.
- `assembleRelease` passed.
- Connected instrumentation was not run in that release pass.
- No complete current-APK device/hardware verification matrix is reported.

Required verification matrix:
1. Visual compare all 30 references in Light and Dark on the exact reference viewport widths (390/412dp), plus 360/393dp and large font scales.
2. TalkBack order/labels, 48dp touch targets, switch semantics, keyboard/focus and dialogs/sheets.
3. API 24 minimum, current Android, POCO/Xiaomi MIUI 14 (or current Xiaomi target), gesture navigation and three-button navigation.
4. First install -> Welcome -> Consent -> empty Home.
5. Home -> Search -> Search Results -> route -> timeline.
6. Add/Edit Route including OSM success/failure, catalogue, reorder/delete/manual stop, pending bus, activity recreation, Save and duplicate-tap protection.
7. Add/Edit Bus including rotation, multi-route attach/detach, delete and persistence.
8. Live tracking at origin and mid-route, waiting, active, pause/resume, weak GPS, GPS disabled, permission revoked, off-route/rejoin, arrival, partial alighting and stop confirmation.
9. Process death/recovery with active, paused, waiting, stop-confirmation and multiple recoverable trips.
10. Home return-to-live card, compass back-navigation, alert insertion/dismissal and Android notification actions.
11. Real OSM/Nominatim/Overpass/OSRM success, rate limit, malformed payload, timeout, captive portal, airplane mode and connectivity return.
12. History partial/normal journeys, manual edit, CSV/JSON/TXT/ZIP exports opened outside the app, cancel export, delete confirmation and data retention.

## 6. Audit boundaries

- Reviewed the uploaded ZIP inventory, HTML files/design tokens, screenshots as design references, current GitHub `main` source tree, current project instructions/versioning, UI implementation plan, checkpoint register, relevant Java classes, XML layouts, values and icon resource map.
- No source files were modified.
- No Gradle command, emulator, device install, connected instrumentation test, GPS/mock-location trip, live OSM request, or visual screenshot capture from the running APK was executed by me.
- The 530-test result is taken from the current GitHub release notes, not reproduced in this audit.
- Pixel-perfect runtime equivalence cannot be certified until actual app screenshots are captured under matching device/theme/font-scale conditions and compared to the supplied reference images.
