# RunTime — Fresh Functionality Audit (Pre-UI)

**Audit date:** 23 December 2026  
**Repository:** https://github.com/binjojoy/RunTime  
**Branch reviewed:** `main`  
**HEAD reviewed:** `fc9cc80763d2f60b0cb54ee1e685fe14b6e0063f` — Fix #17, `0.3.6-alpha`  
**Current version:** `0.3.6-alpha` / `versionCode 14` / Room schema `8`  
**Scope:** Functional correctness, domain logic, persistence, recovery, data integrity, original feature coverage and release readiness. UI layout, styling and visual redesign were deliberately not reviewed.

---

## 1. Overall verdict

**Do not start the UI phase quite yet.** Fixes #12–#17 are present in the current source and their earlier reported defects are largely closed. However, this pass found three remaining correctness issues worth fixing first:

1. **Route deletion can delete completed journey history.** `TripEntity` has a `CASCADE` foreign key to `RouteEntity`, while `CorridorSaveRepository.deleteRoute()` blocks only active/recoverable journeys. A route with completed historical trips can therefore be deleted and take those trips with it.
2. **A pending Stop Trip / alighting confirmation is not included in process-death recovery.** It exists in the live session snapshot but not in `TrackingRecoveryStore.RecoveryState`. A process death during the prompt loses the pending user decision.
3. **Partial journeys can be shown/exported with the full-route expected duration.** `TripAnalytics` currently calculates expected duration from the planned destination ETA even when actual duration ends at an intermediate alighting stop. That comparison is misleading.

There is also a documentation/status problem: `not_fixed.md` still labels the pre-Fix #13 ETA as unfinished and leaves many implemented features unchecked. It currently mixes genuine defects, implementation-complete-but-device-unverified work, accepted limitations and original-plan items that have not been assessed.

These are narrow functional/data-integrity corrections, not new features. Once they are fixed, the remaining pre-UI work is primarily verification of real device/network/migration scenarios. I found no basis in this code review for another broad functionality implementation phase.

## 2. Repository and release baseline

The latest `main` commit is `fc9cc807` and the latest published release is [`v0.3.6-alpha`](https://github.com/binjojoy/RunTime/releases/tag/v0.3.6-alpha). The release contains `RunTime-v0.3.6-alpha-debug.apk`, uses version code 14 and reports Room schema 8.

The current Gradle configuration is Java 17, XML Views/ViewBinding, compile SDK 37, target SDK 36 and minimum SDK 24. Room is 2.8.5 using `annotationProcessor`. No version or source files were changed as part of this audit.

The recent release sequence maps Fix #12–#17 to `0.3.1-alpha`–`0.3.6-alpha`, version codes 9–14. The release notes report unit-test counts increasing from 236 to 326. They also report that Fix #15, #16 and #17 connected-device/instrumentation verification was not performed in their release passes. Fix #13 release notes report manual on-device verification was performed. These are release-note claims; I did not run Gradle, install an APK or perform device tests during this audit.

## 3. Confirmed remaining fixes

### P1 — Route deletion can cascade-delete journey history

**Evidence in current code:**

- `app/src/main/java/com/titandev/runtime/data/local/entity/TripEntity.java` declares a foreign key from `trips.routeId` to `routes.routeId` with `onDelete = CASCADE`.
- `app/src/main/java/com/titandev/runtime/data/local/CorridorSaveRepository.java`, `deleteRoute(...)`, checks `RouteUsageGuard.isRouteInUse(...)` and then directly calls `routeDao().deleteRoute(route)`.
- The guard is designed to protect active/recoverable sessions; completed trips do not block deletion.
- There is no route-history check in the delete method. The repository test covers route-in-use and a route without a current session, but not deleting a route that has completed history.
- `not_fixed.md` already warns about this at its Fix #16 follow-up entry.

**Impact:** A caller of the repository delete method can remove the route and silently cascade-delete all trips referencing it. Child stop logs and telemetry can also be deleted through their own trip foreign keys. The method is not currently wired to a route-delete screen, so I am treating this as a latent repository/data-integrity bug rather than claiming there is an exposed user action today.

**Required correction:** Refuse route deletion whenever *any* trip row references that route, regardless of journey status. Return an explicit result such as `ROUTE_HAS_HISTORY`. Keep the existing active/recovery guard. Do not delete, migrate or detach historical trips in this correction. Add tests proving the route, trips, stop logs, telemetry and suggestion references remain intact after a refused deletion; retain the existing ability to delete a route with no trips and no active/recovery use.

### P1/P2 — Pending alighting confirmation is lost after process death

**Evidence in current code:**

- `LiveTrackingService.beginStopConfirmation()` stores `pendingStopRequestMillis`, `stopConfirmationPending`, `pendingAlightCandidate`, `pendingAlightStopIndex`, `pendingAlightStopId` and `pendingAlightStopName`.
- `TrackingSessionStore.LiveSnapshot` includes the pending confirmation fields. This covers the live in-process observation path.
- `TrackingRecoveryStore.RecoveryState` does not contain those fields.
- `LiveTrackingService.persistRecoveryState(...)` serializes tracking counters, route progress, stop indexes and location state, but does not save the pending alighting choice.
- `TrackingRecoveryCodec` uses Gson over `RecoveryState`, so backward-compatible optional fields can be added without a Room migration.
- `not_fixed.md` explicitly records this outstanding Fix #14 follow-up.

**Impact:** If Android kills the process while the Stop Trip confirmation is visible, the user resumes an interrupted journey but the pending stop/alighting request is gone. The app does not fabricate an alighting event, which is safe, but it does not preserve the interrupted user decision as expected.

**Required correction:** Persist the fact that a stop request is pending and its candidate details. On explicit user-initiated resume, do not blindly trust the old candidate: first pass the existing fresh-fix/resume verifier, then re-evaluate stop proximity, accepted GPS quality, current stop/dwell state and `StopAlightDecision`. Re-show the confirmation only if the candidate remains valid. If the vehicle has moved or evidence is no longer valid, clear the pending prompt and continue in the safe active/waiting state with an honest notice. Never auto-confirm alighting, infer it solely from stationary GPS, or set destination-arrival fields for a partial journey.

Add codec backward-compatibility tests, policy/domain tests and service/recovery tests for a pending candidate, generic stop request with no candidate, invalid/stale stop ID, moved-away fresh fix, user chooses keep tracking, user confirms alighting exactly once, and the old snapshot format. No Room migration should be needed unless the implementation finds a reason not to use the current JSON recovery store.

### P2 — Partial journey expected duration is incorrectly based on the full destination

**Evidence in current code:**

- `TripAnalytics.from(...)` always computes `expectedDurationSec` from `trip.initialExpectedArrivalMillis - startMillis`.
- For a partial journey, `TripEntity.isPartialJourney()` is true, `actualCompletionMillis` is the intermediate alighting time, and `endStopId` deliberately remains the planned destination.
- The same `TripAnalytics` value is consumed by history detail and `TripExportFormatter`, so the mismatch is not only a screen display issue; it can also enter exported summaries.
- Existing `TripAnalyticsTest` has no partial-journey expected-duration test.

**Impact:** A partial journey's actual duration ends at the alighting stop, but its expected duration describes the entire route to the original destination. Comparing the two produces an invalid duration/deviation impression. The destination arrival status being unavailable does not by itself prevent this separate expected-duration field from being populated.

**Required correction:** Return expected duration as unavailable for `ALIGHTED_EARLY` journeys unless the app has a trustworthy per-stop expected-arrival baseline for the actual alighting stop. The current `TripEntity` full-route destination ETA is not enough to calculate that. Keep full-route expected duration unchanged for normal destination-reached trips. Verify the detail model and JSON/CSV/TXT exports all use the corrected shared analytics result; do not redesign the UI.

## 4. Fixes #12–#17 source review

| Fix | Current source assessment | Remaining concern |
|---|---|---|
| #12 GPS simulation | Implemented. `GpsSimulationEngine` models acceleration/cruise/braking, mapped-stop dwell and terminal dwell; `LiveTrackingService` feeds simulated fixes through the normal location pipeline and separates synthetic-trip identity from active feed state. | Manual simulator verification is still required on a device; no further code fix identified in this pass. |
| #13 live ETA | Implemented. `LiveEtaProjection` recomputes remaining-route estimates from accepted progress, observed stop times, stable speed evidence and validated history. `TimelineViewModel` carries `LiveStopSnapshot`; `TimelineStopAdapter` uses live per-stop reach/leave values separately from the baseline. | The old `not_fixed.md` delay-only claim is stale. Fix13 release notes report device verification. No additional code fix identified. |
| #14 partial journey | Implemented. Explicit intermediate-stop confirmation, `ALIGHTED_EARLY` outcome, separate alighting fields, honest actual end time, export/history semantics and exclusion from full-destination learning are present. | Pending alighting confirmation is not persisted across process death (Fix above). Partial expected-duration semantics also need correction (Fix above). |
| #15 recovery | Substantial implementation present: multiple per-trip snapshots, explicit Resume/Keep/Discard choices, validated fresh-fix resume, analyzer restore and no automatic service restart. | Device-level and service-flow verification remains incomplete; no recovery UI/service instrumentation coverage is reported in the release notes. Fix the pending-alighting-state gap as part of recovery hardening. |
| #16 route/data isolation | Active/recoverable route edits are guarded; historical coordinate corrections are stored on the trip's stop-time log rather than mutating the shared `StopEntity`; Room migration 7→8 exists. | Route deletion is unsafe in the presence of history (Fix above). Device verification of edit blocking and log-scoped corrections remains pending. |
| #17 permission/OEM handoff | Public App Details fallback, contextual instructions, feature-specific permission checks and best-effort resolved MIUI shortcut are implemented. | MIUI 14 and standard Android end-to-end verification remains pending. No further source defect confirmed. |

## 5. `not_fixed.md` reconciliation findings

The file needs a factual rewrite before it can be trusted as the checkpoint register.

### Stale entries that should not remain under `Not fixed`

- The Fix 1 / Fix 4 statements that live ETA is only `initialExpectedArrival + delay`, has no remaining-route projection and uses fixed `0.75` confidence are superseded by Fix #13. The current source and tests demonstrate the live projection and per-stop wiring.
- Several Fix #3–#10 entries say that host build/unit tests or core functionality are not implemented even though later Fix #11–#17 release records document implementation and newer test runs. Preserve genuinely pending device/network checks, but do not leave old implementation descriptions as open defects.
- The original PDF checklist at lines 119 onward is explicitly marked “No status audit has been performed.” Its unchecked boxes are therefore not reliable evidence that the functionality is absent. It needs a status pass against current source and tests.

### Entries that are still valid

- Stop/alighting confirmation persistence after process death (confirmed source gap).
- Route deletion and historical trip cascade risk (confirmed source/data-model gap).
- Fix #15 user-facing/service resume test coverage and manual device verification.
- Fix #16 manual verification for route-edit guard, stop-log location correction and v7→v8 migration.
- Fix #17 manual MIUI 14 / standard Android verification.
- Live OSM / Overpass / OSRM verification and seed coordinate uncertainty remain operational data/network checks, not proven by mocked responses.

### Items to classify as limitations or deferred work, not automatically as fixes

- No official or verified live bus timetable feed exists. `ScheduleEvidence` correctly distinguishes user-entered usual departure, learned patterns and unavailable verified schedules.
- No trustworthy live traffic feed exists. GPS-based slow-congestion estimates are not confirmed external traffic data.
- GPS movement along a route cannot prove that the device is on the selected bus or distinguish every other vehicle. This is a known sensor/evidence limitation, not a bug that can be solved by relabeling the current heuristic.
- Activity Recognition suggestions are an opt-in separate journey-detection flow; they are not integrated as confirmed vehicle-exit evidence in `LiveTrackingService`.
- Unmapped stops remain in ordered routes but cannot be used as coordinate-based boarding/alighting matches. Do not fabricate coordinates.
- Stop-code uniqueness, a fixed code catalogue, route renaming and route-delete UI are not established as original functional requirements; do not create new feature scope from these observations.
- Telemetry retention/pruning and wider mock-data isolation are policy/test-environment questions noted in `not_fixed.md`, not immediate correctness fixes for this UI handoff unless explicitly promoted by the product plan.

## 6. Original-plan feature coverage (non-visual assessment)

Using the original missing-functions list copied into `not_fixed.md`, the current source/release history supports the following status for non-visual functionality:

- **Implemented in code:** onboarding/entry flow, permission handling foundations, route discovery and ordered corridor/stop management, bus-to-route associations, live tracking lifecycle, boarding/route verification, ETA/history foundations, stop logging, history analytics/editing, trip-scoped JSON/CSV/TXT/ZIP export, settings, diagnostics, opt-in journey suggestions, developer GPS simulation, process recovery, partial journeys and permission handoff. I found no full local database import/restore workflow in the current application source tree; the README should not claim one unless a specific importer is identified.
- **Implemented but needs real-device/network verification:** manual stop search/route editing, Overpass stop discovery and relation enrichment, OSRM route retrieval/retry, GPS filtering and route rejoin, notifications/actions and permission revocation, real SAF exports, process-death resume, route edit guard and log corrections, MIUI settings handoff, seed-coordinate accuracy.
- **Not a current app capability / accepted limitation:** verified timetable, real-time traffic feed and definitive bus identity detection. The present app should describe these honestly rather than claim they exist.
- **UI scope intentionally not assessed:** visual quality, screen composition, navigation presentation, stop-timeline appearance, telemetry-bar presentation, compass/bearing display and other visual checklist items. The user explicitly reserved UI review for the next phase; no verdict on those screens is made here.

**PDF access note:** `runtime_version_0.2.pdf` exists in the repository root, but the repository connector exposed only UTF-8 text and the PDF binary could not be rendered through the available preview path in this audit. I reviewed the feature checklist copied into `not_fixed.md`; I am not claiming to have independently inspected every page of the PDF itself. A future exact PDF review can be done from a mounted local copy if needed.

## 7. Verification still required before Beta

The release notes show that a substantial automated test suite exists, but the latest releases explicitly leave several high-risk paths without connected/device validation. At minimum, complete these before beta:

1. Run `assembleDebug`, `testDebugUnitTest`, instrumentation compilation and **connected** instrumentation tests against the current final code, including chained migrations to schema 8.
2. Test process-death recovery on a physical device for active, paused, waiting, multiple-candidate, corrupt/stale, missing-record and permission-revocation cases. Include the pending-alighting-confirmation path after Fix #19.
3. Test real GPS or controlled mock-location journeys on representative route shapes: normal movement, stop dwell, skipped stops, off-route/rejoin, GPS loss, destination arrival and partial alighting.
4. Verify Fix #16 route edit blocking and log-scoped correction after upgrade from an installed schema-7 database to schema 8.
5. Verify Fix #17 on Xiaomi/MIUI 14 and a standard Android device, including returning from Settings without granting the permission.
6. Verify Overpass/OSRM success, timeout, rate-limit/server failure and retry behaviour against real endpoints; do not treat local mock-server responses as proof of live service availability.
7. Open actual SAF-created JSON/CSV/TXT/ZIP exports in external apps and verify cancellation writes nothing and trip deletion preserves unrelated route/bus/history data.
8. Run a repeated-trip soak on the intended device(s), checking ETA behaviour, notification state, battery restrictions, no duplicate/fabricated journeys and no history loss.

## 8. Documentation defects to correct

- `README.md` still describes the project as `0.2.x-alpha` and says the 0.2.x phase is current, while the actual release is `0.3.6-alpha`. It also describes offline routing/ETA capabilities too broadly; wording should distinguish offline access to saved route data from external OSM route lookup, and learned schedule evidence from a verified timetable. Its “Complete Data Portability” bullet claims import and export of transit databases, but the current source tree exposes trip-level JSON/CSV/TXT/ZIP export (`TripExportRepository` / `TripExportFormatter`) and no database-import workflow was found in the reviewed tree/search. Do not advertise database import unless a separate implementation is identified.
- `genral_fix_instructions.md` still contains a Room schema v6 baseline and old migration list in its mandatory rules, although the database is schema 8. It also has multiple overlapping sections and must not contradict the active workflow.
- `.agents/rules/fix-workflow.md` still calls `v0.3.3-alpha` the default main baseline in its branch section, even though `main` is now `v0.3.6-alpha`.
- `versioning_instructions.md` and `.opencode/skills/runtime-version-management/SKILL.md` do not define beta/stable gates. The skill's current-baseline mapping is stale at `0.3.0-alpha` / code 8 / schema 6.
- Reconcile the status register after Fix18–20 and retain historical audit files as historical records rather than silently rewriting them.

## 9. Final recommendation

Complete a documentation reconciliation first, then implement the three narrow fixes in order:

1. Fix #18 — prevent route deletion when any trip history references the route.
2. Fix #19 — persist and safely re-evaluate a pending stop/alighting request during explicit process recovery.
3. Fix #20 — make expected duration unavailable for partial journeys unless an actual alighting-stop baseline exists.

After these fixes and their automated/device verification, the functional scope can be considered ready for the UI phase. Do not expand this into new timetable, traffic-feed, bus-identity, telemetry-retention or other feature projects during this handoff.
