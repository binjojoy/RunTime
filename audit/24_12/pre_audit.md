# RunTime — Fresh Pre-UI Readiness Audit

**Audit date:** 24 December 2026  
**Repository:** https://github.com/binjojoy/RunTime  
**Branch / revision reviewed:** `main` — `75564340ad05caddc256d484251cc8ae18cb2938`  
**Release baseline:** `0.3.9-alpha`, `versionCode 17`, Room schema `8`  
**Scope:** functional logic, data integrity, lifecycle/recovery, persistence, migrations, analytics/export, and verification status. UI layout, visual design, and styling were intentionally not reviewed.

## Executive result

**Recommendation: hold the formal pre-UI sign-off for one small correctness fix.** I did not find a new P0/P1 defect in Fixes #18–#20. The three fixes are substantially implemented as intended. I did find one P2 integration defect in the older stop-time correction path: manually editing the actual alighting stop of a partial journey does not update the trip-level alighting/completion timestamps. That can make the edited stop log disagree with the history duration and exported summary.

Once that is corrected and covered by tests, the code is suitable to move into the UI phase from a source-review perspective. The outstanding device, connected-instrumentation, migration, and live-network checks in `not_fixed.md` must still be completed before treating the app as beta-ready.

## Repository state and verification boundary

- `main` points to `75564340ad05caddc256d484251cc8ae18cb2938`; the matching release is `v0.3.9-alpha`.
- Gradle declares Java 17, XML Views/ViewBinding, `minSdk 24`, `targetSdk 36`, `compileSdk 37`, Room 2.8.5, and Room schema 8.
- The v0.3.9 release notes report `assembleDebug`, `testDebugUnitTest` (337 tests, no failures), `assembleDebugAndroidTest` compilation, and `assembleRelease` success. The release artifact is a **debug-signed APK**, not a production-signed distribution build.
- No GitHub Actions workflow/configuration was present in the repository tree, and the latest commit had no CI status runs. I therefore could not independently verify the release build or run the Gradle tests in this environment.
- The latest release notes explicitly say connected instrumentation tests and manual on-device checks were not run/reported for Fix #20. Fix #19's wiring tests were compiled but not run on-device.
- The original `runtime_version_0.2.pdf` is in the repository, but its binary content could not be opened through the available GitHub/web file access. I used the current `not_fixed.md` checklist and source instead; I am not claiming to have independently inspected every page of that PDF.
- No app source files were changed during this audit.

## Findings

### P2 — Partial alighting-stop manual edits leave trip-level end timestamps stale

**Affected files**

- `app/src/main/java/com/titandev/runtime/data/local/StopTimeEditRepository.java` — [line 71](https://github.com/binjojoy/RunTime/blob/75564340ad05caddc256d484251cc8ae18cb2938/app/src/main/java/com/titandev/runtime/data/local/StopTimeEditRepository.java#L71)
- `app/src/main/java/com/titandev/runtime/domain/StopTimeEditRules.java` — [line 75](https://github.com/binjojoy/RunTime/blob/75564340ad05caddc256d484251cc8ae18cb2938/app/src/main/java/com/titandev/runtime/domain/StopTimeEditRules.java#L75)
- `app/src/main/java/com/titandev/runtime/ui/history/TripDetailBottomSheet.java` — [lines 114–120](https://github.com/binjojoy/RunTime/blob/75564340ad05caddc256d484251cc8ae18cb2938/app/src/main/java/com/titandev/runtime/ui/history/TripDetailBottomSheet.java#L114-L120)

**Why it is a real path:** the trip detail screen opens the stop-time editor for every stop-log row. The repository currently decides whether a log is the destination using only `trip.endStopId.equals(log.stopId)`. For a partial journey, the actual endpoint is `trip.alightingStopId`, not the planned `endStopId`.

`StopTimeEditRules.apply()` deliberately avoids treating the planned destination as a real arrival for partial journeys (`isDestinationStop && !trip.isPartialJourney()`). That avoids fabricating a destination arrival, but there is no corresponding branch for the actual alighting stop. Consequently, editing that alighting log changes its `actualReachMillis`, `actualLeaveMillis`, `dwellSec`, provenance, and the trip dwell counter, but leaves `trip.actualAlightingMillis` and `trip.actualCompletionMillis` unchanged. `TripAnalytics` uses the trip-level completion timestamp for actual duration, and exports use the shared analytics/trip summary, so the corrected stop log can disagree with the journey duration/end time.

The current test `partialJourneyDestinationEditNeverFabricatesDestinationArrival()` verifies that editing the **planned destination** does not invent an arrival. It does not test editing the **actual alighting stop**.

**Suggested narrow correction:** distinguish the actual endpoint by outcome:

- normal destination-reached trip: `endStopId` is the endpoint;
- partial trip: `alightingStopId` is the endpoint;
- editing the planned destination log on a partial trip must continue to leave destination-arrival fields unavailable.

For a partial endpoint edit, update `actualAlightingMillis` and `actualCompletionMillis` consistently with the chosen stop-time event semantics, while keeping `actualArrivalMillis` and arrival deviation unavailable. Add unit and Room repository tests asserting that the edited alighting log, history actual duration, and JSON/CSV/TXT/ZIP exports remain consistent. The test should also prove that editing the planned destination of the same partial trip still does not fabricate a destination arrival.

This is a P2 data-correctness issue, not a data-loss issue. I recommend addressing it as **Fix #21** before declaring the pre-UI functional audit clean.

### Fix #18 — Route deletion history guard: source review passed

The repository now checks the route’s active/recoverable usage and then counts **all** trip rows referencing the route, regardless of status/outcome/manual/synthetic flags, before deletion. That count is inside the same Room transaction as the route lookup/delete. Since `TripEntity.routeId` has an `ON DELETE CASCADE` foreign key, this all-status count is the necessary protection against cascading away completed/cancelled/interrupted trip history.

The repository test coverage includes completed history with child logs/telemetry and suggestion references, cancelled/interrupted rows, no-history route deletion, and preservation of shared route/stop/bus relationships. Fix #18 release notes report connected instrumentation success on the developer's POCO M2 Pro (Android 12). No new source-level defect was found in this guard.

### Fix #19 — Pending Stop Trip/alighting recovery: code wiring looks coherent; lifecycle proof is outstanding

The pending request fields are present in `TrackingRecoveryStore.RecoveryState`; the service writes them immediately when the Stop Trip prompt is opened and when the user chooses Keep Tracking. Old JSON snapshots remain compatible through default field values. On recovery, the pending choice is held while the service waits for `GpsFixFilter` and `RecoveryResumeVerifier`; only after an accepted fresh, route-consistent fix does `PendingStopRecoveryPolicy` re-check route identity, stop index/ID/name, mapping, age, GPS quality, current matched stop, active stop log, route progress, and stationary/halt evidence. The service re-shows a prompt; it does not auto-confirm alighting.

I did not find an obvious source-level flaw in that sequence. However, the instrumentation test named `servicePendingCandidateWiring_persistsAndReloadsAcrossProcessDeath` exercises the persistence helper and a fresh SharedPreferences read; it does not kill and recreate the Android process or drive the complete `LiveTrackingService` recovery lifecycle. The release notes say connected instrumentation and manual process-death checks remain outstanding. Therefore this is **implemented, not fully verified**.

Before beta, verify on a physical device: process death while the prompt is open; resume at the same valid stop; resume after moving away; stale request discard; generic prompt; Keep Tracking; explicit partial-alight confirmation; and process death during recovery verification without adding gap time/distance.

### Fix #20 — Partial expected-duration calculation: source review passed

`TripAnalytics` keeps the normal full-route calculation unchanged. For partial journeys it does not use `initialExpectedArrivalMillis`; it looks for a stop-time log belonging to the same trip and matching `alightingStopId`, and only uses that log's preserved `predictedReachMillis` if it is after the journey start. Missing/mismatched/unusable alighting-stop baselines correctly produce unavailable expected duration. The `StopTimeLogEntity` keeps initial service-class prediction separate from live prediction and map baseline, so the selected field is appropriate for this purpose.

Tests cover no baseline, wrong planned-destination log, matching alighting-stop baseline, baseline at/before journey start, and a log belonging to another trip. The export tests cover the no-baseline case across formats. No new source-level defect was found in Fix #20. Physical-device/detail/export verification remains pending in `not_fixed.md`.

## Other important checks

- **History deletion scope:** the user-facing history list is backed by `observeCompletedTripHistory()`, whose query selects completed trips only. The suspected path where a user deletes an active/recoverable trip from the ordinary history sheet is therefore not exposed by the current history list. I did not classify this as a defect.
- **Trip deletion:** `TripHistoryRepository.deleteTrip()` removes the selected trip's stop logs and telemetry transactionally and clears `confirmedTripId` references; it does not delete route, stop, bus, or `bus_routes` rows.
- **Route/history isolation:** historical location corrections are stored on `StopTimeLogEntity`, not the shared `StopEntity`; this avoids changing the location of a stop across other routes/trips.
- **Database:** Room schema is 8 and `AppDatabase` registers migrations 1→2 through 7→8. No destructive-migration fallback was found. The code is designed to preserve existing local records, but the current register still marks some populated upgrade-path/device checks pending (notably 7→8 and an older 1→2 fixture replay).
- **Partial journeys:** full-destination arrival remains unavailable for `ALIGHTED_EARLY`; partial journeys are excluded from full-destination arrival/schedule/ETA learning. The new Fix #20 expected-duration path is separate from live ETA and destination-arrival status.
- **No unfinished stubs found:** repository search for `TODO`, `FIXME`, `XXX`, `UnsupportedOperationException`, `not implemented`, and destructive Room migration fallback returned no relevant source hits.
- **Network/offline claims:** README and `not_fixed.md` now distinguish saved local route data from network-dependent OSM search/geometry and avoid claiming a verified timetable, confirmed live traffic feed, or definitive bus-identity detection.

## Verification still outstanding in `not_fixed.md`

This is the main distinction between “the code has been implemented” and “the system is validated end-to-end.” The current register still lists manual/device/network/instrumentation checks for several major workflows, including:

1. Fix #15 recovery across active/paused/waiting states, multiple unfinished trips, corrupt/missing data, permission revocation, and Keep Interrupted/Discard.
2. Fix #19 process-death recovery while the Stop Trip prompt is open and the full fresh-fix/re-prompt path.
3. Fix #16 populated schema-7→8 upgrade and route-edit guard on-device.
4. Fix #14 partial alighting on-device and legacy v1/v2→v7 migration tests.
5. Fix #17 MIUI 14 and standard Android permission/OEM handoff.
6. Fix #12 simulator and Fix #6 live tracking flows on real/mock locations.
7. Real Overpass/OSRM success/failure, SAF files opening outside the app, and route-seed data quality. The register notes unresolved/unmapped/approximate stops in the Aluva–Kothamangalam seed data.

These are not all code blockers for starting visual design, but the project’s own `versioning_instructions.md` makes successful connected instrumentation, migration tests, and device verification part of the later beta-entry gate. They should remain explicitly tracked; a passing host-unit-test count is not a substitute.

## Go / no-go

- **Fixes #18–#20 source logic:** pass, with the partial-stop-edit integration exception above.
- **Critical P0/P1 source-level blocker found in this pass:** none.
- **P2 correctness blocker:** partial alighting-stop manual edit does not synchronize trip-level end timestamps.
- **Formal pre-UI sign-off:** not yet clean until Fix #21 is corrected/tested and the key verification tasks are recorded as complete or explicitly accepted.
- **UI planning:** safe to begin discussing visual direction, screen inventory, and design instructions. I recommend not starting the UI implementation branch until Fix #21 is closed, so the UI phase begins from a functionally consistent baseline.
- **Beta/stable readiness:** no. The current artifact is debug-signed alpha, and several connected/device/network checks remain outstanding.

**Bottom line:** the latest three fixes are largely sound and I did not uncover a critical regression in their primary paths. There is one concrete partial-journey/history-edit edge case to close before calling the pre-UI baseline fully clean. After Fix #21, you can move into `0.4.0-alpha` UI implementation while keeping the remaining real-device verification debt visible.
