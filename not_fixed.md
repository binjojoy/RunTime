# RunTime — Not Fixed / Checkpoint Register

Purpose: track known non-UI gaps and the original `runtime_version_0.2.pdf` missing-functions checklist.
This file is for reference and checkpoint marking only. Do not implement items from this file unless the user explicitly assigns a fix.
After every completed fix, review this file against the current build, add any issues the build still does not fix under `Not fixed`, and move resolved items under `Fixed`.

## Not fixed

### FIX 1 follow-up checks (non-UI)

#### 1. Recovery is still interruption-only, not true resume
- [ ] Recovery state is persisted with timers, status, speed, distance, last location, and stop index, but on next launch the only choices are:
  - keep as `INTERRUPTED`
  - mark as `CANCELLED` via “Discard”
- [ ] There is no path to restore the saved state into `LiveTrackingService` and continue tracking.
- [ ] `START_NOT_STICKY` means process death does not automatically restart tracking; the user must reopen the app.
- [ ] “Discard” marks the trip `CANCELLED` rather than deleting it; confirm that this is intended.
- [ ] Database fallback only picks the first recoverable trip if multiple unfinished trips exist.
- [ ] Future check: decide whether resume-after-process-death is required, and verify multi-unfinished-trip handling.

#### 2. Live ETA is still a simple delay-adjusted estimate
- [ ] Current live prediction is essentially original expected arrival + accumulated delay.
- [ ] It does not recalculate a fresh ETA from remaining distance, current segment, current speed, remaining stops, or updated road data.
- [ ] Prediction confidence is hard-coded to `0.75` for live GPS adjustment; there is no calibrated confidence model.
- [ ] This is partly deferred to Fix 4 / `0.2.2-alpha`, not a FIX 1 completion item.
- [ ] Future check: keep baseline untouched, but verify realistic remaining-time updates under real movement and delays.

#### 6. Telemetry lifecycle is incomplete
- [ ] Sampled telemetry is stored, but there is no retention policy, size cap, pruning job, or automatic cleanup.
- [ ] `deleteSamplesForTrip` exists but is not wired into normal cancellation/discard cleanup; cancelled/mock trips can leave telemetry samples behind.
- [ ] Telemetry samples are not yet used by ETA learning or history calculations; they are storage-only.
- [ ] Future check: define retention/cleanup, ensure discard/cancel cleanup if desired, and confirm how telemetry will be consumed.

#### 7. Synthetic/mock data tagging is not end-to-end
- [ ] `isSyntheticDebugData` exists and ETA learning excludes flagged trips.
- [ ] There is no current runtime path that sets the flag to `true`.
- [ ] Mock routes, stops, buses, and trips created through normal mock-server flows are therefore not automatically marked synthetic; cleanup still depends on manual DB backup/restore.
- [ ] Future check: add a reliable debug/test tagging or isolated-profile workflow before relying on automated mock-data cleanup.

#### 8. v1 → v2 migration has not been replayed from a fresh legacy fixture
- [ ] Non-destructive migration code exists and the upgraded device DB showed schema version 2 with valid Room schema identity.
- [ ] It was not re-run from a fresh real v1 dataset in the latest verification pass.
- [ ] Future check: test upgrading from an actual `0.1.0-alpha` database containing:
  - completed and incomplete legacy trips
  - legacy bus-route relationships
  - stop logs
  - existing routes/stops
- [ ] Verify all rows survive and only incomplete legacy trips become `INTERRUPTED`.

#### 10. FIX 3 follow-up checks (non-UI)
- [ ] Manual-stop search/projection, full stop controls and saved-route editing pass the host build and unit tests, but the full manual phone checklist and connected instrumentation tests were not recorded before release.
- [ ] Editing a saved route does not offer route-name renaming; it preserves the existing route name and edits ordered stops only.
- [ ] There is no guard preventing a saved route from being edited while a trip on that route is active; live tracking keeps its in-memory corridor snapshot until restarted.
- [ ] Stop-code rules enforce trim/uppercase and PASSING_STOP = null (including SQLite triggers), but do not enforce code uniqueness across stops or a fixed list of valid codes.
- [ ] Live OSM place-search results for manual stop placement and the saved-route edit flow need mock-server/device verification (no live network claim is made).

#### 11. FIX 4 follow-up checks (non-UI)
- [ ] Host `assembleDebug`/`testDebugUnitTest` and device verification for the new saved-route card states (`~min (Class)` only with one attached bus class; distance-only/no-class/multiple-class states) have not been run yet.
- [ ] Real-device verification of historical learning with at least three completed same-route/same-service-class trips in the weekday/weekend and departure window is still pending; no machine-learning accuracy claim is made.
- [ ] Live prediction remains the existing initial service-class baseline plus accumulated-delay estimate (tracked under item 2 above); Fix 4 did not change the protected ETA/baseline calculations.

#### 12. FIX 5 follow-up checks (non-UI)
- [ ] Host `assembleDebug`/`testDebugUnitTest` and device/mock-location verification for the four boarding scenarios (at origin, at a recognised intermediate stop, away from route, walking near the stand) have not been run yet.
- [ ] Activity Recognition transition flow and true in-vehicle/boarding/disembark confirmation are still not implemented for live tracking (Fix 8 added opt-in background activity-recognition journey suggestions only; it did not wire transitions into `LiveTrackingService`); the manual Confirm departure fallback is the only non-GPS departure confirmation.
- [ ] Sustained forward movement can show that the device is moving along the route in the travel direction, but cannot prove the moving vehicle is the selected bus or distinguish a fast cyclist/other vehicle above the configurable speed threshold; there is no vehicle-identity sensor.
- [ ] Automatic departure confirmation requires fresh, accurate GPS fixes with usable speed or derived displacement/bearing; persistent GPS loss keeps the trip waiting until fixes return or the user manually confirms.
- [ ] Unmapped stops (`hasCoordinates = false`) remain in stop order and ETA output but can never be automatic geo-matched boarding points; only mapped origin/intermediate stops can be recognised.

#### 13. FIX 6 follow-up checks (non-UI)

- [ ] Host `assembleDebug`/`testDebugUnitTest` and instrumentation verification for the new route matcher, GPS fix filter, time-aware dwell/halt classifier, traffic evidence rules and rewritten `TrafficAndHaltAnalyzerTest` have not been run yet.
- [ ] Progressive route matching, GPS noise filtering, off-route handling and recovery from long jumps/loops/rejoin are implemented in code but still need device/mock-location verification of noisy GPS, off-route excursions and route rejoin behavior.
- [ ] Time-aware dwell/halt classification (brief pauses ignored, excess stop dwell without evidence, sustained slow movement as congestion estimate only) needs device verification.
- [ ] Confirmed traffic still requires trustworthy external evidence; no live traffic feed integration exists (owned by later fixes).
- [ ] Expected stop dwell still uses service-class defaults plus the `15` second grace buffer; stop-specific or learned dwell timing is not yet used, and slow-movement congestion remains a GPS-only estimate (no live traffic feed).
- [ ] Destination arrival enters `ARRIVAL_PENDING` after sustained stationary evidence at the destination; real vehicle-exit evidence is not implemented (ActivityRecognition work is owned by Fix #8), so the manual Confirm arrival fallback is the only completion path.
- [ ] Activity Recognition transition flow and true in-vehicle/boarding/disembark confirmation are still not implemented for live tracking (Fix 8 added opt-in background activity-recognition journey suggestions only; it did not wire transitions into `LiveTrackingService`).
- [ ] Live timeline stopwatch removal and the final trip-summary breakdown (moving, dwell, confirmed traffic, unexpected halt and slow-congestion estimate) need visual/device verification.
- [ ] Stop time logs gain segment delay estimate, segment unexpected halt, dwell, passage-inference flag and timing source, but end-to-end verification of these fields on device is pending.

#### 14. FIX 7 follow-up checks (non-UI)

- [ ] Host `assembleDebug`/`testDebugUnitTest`, instrumentation execution for `BusRouteRepositoryTest`, and phone verification of the Routes destination, discovery filters, existing-bus multi-route attach/detach/edit, and schedule evidence have not been run yet.
- [ ] Schedule evidence only learns one typical departure per route/service class or per bus from at least three valid completed trips; it does not yet segment by weekday/weekend or departure time window, and it never provides a verified timetable or live schedule feed.
- [ ] Completed trips with no valid observed (non-inferred, non-manual) stop log are excluded from schedule learning; older or partial history can therefore show the "not enough completed trips" state.
- [ ] Saved-bus management supports add, edit, attach and detach from Routes; deleting a saved bus record is not offered from that sheet.

#### 15. FIX 8 follow-up checks (non-UI)

- [ ] Host `assembleDebug`/`testDebugUnitTest`, instrumentation migration 5->6 and device/mock-location verification for opt-in automatic journey suggestions have not been run yet.
- [ ] Device verification is still needed for the permission flow (activity recognition, foreground location, background "Allow all the time" location), default-off preference, transition/location/timeout registration, stop-on-exit/disable cleanup, suggestion card actions (Confirm, Not a bus, Dismiss, Disable suggestions), Delete detection data, and non-destructive upgrade with existing routes/stops/trips preserved.
- [ ] Detection is heuristic and cannot prove vehicle identity: a car or other vehicle following a saved route in the expected direction at bus-like speeds can still produce a pending suggestion; it is never added to history unless the user confirms it.
- [ ] Automatic detection is not integrated into live trip tracking: `LiveTrackingService` still lacks real vehicle-exit/boarding/disembark confirmation from activity transitions (tracked under Fix 5/6 follow-up checks above).
- [ ] Detection depends on Google Play Services activity recognition and background location permission (plus OEM battery allowances on some phones); without those permissions the feature stays off, and aggressive OEM battery management may delay or drop transitions/location checks.
- [ ] Suggestions only match saved routes that have usable polyline geometry and at least two mapped stops; travel on unsaved routes or routes with unresolved geometry is ignored. Walking-near-stand is rejected only via the vehicle-window, walking-duration, progress, speed and endpoint heuristics, not a dedicated pedestrian classifier.
- [ ] Only one pending suggestion is kept: when a newer accepted detection is stored, older pending suggestions are automatically marked dismissed. Detection sessions are bounded transient local JSON (max 180 samples, 45-minute cap) and are cleared after evaluation, disable or delete.

### runtime_version_0.2.pdf — Missing Functions & Features Checklist

Copied from `runtime_version_0.2.pdf` as the original missing-functions baseline. No status audit has been performed against this checklist yet.

#### Onboarding & Entry
- [ ] Splash gate routing to first-run onboarding or main app
- [ ] Welcome/setup screen explaining offline tracking, permissions, and first-use empty states
- [ ] One-time battery/background guidance and app-info shortcut for aggressive OEMs
- [ ] Permission flow handling foreground location, background location, and notifications cleanly

#### Corridor Discovery, Search & Stops
- [ ] Explicit origin/destination search and selectable results
- [x] Available-bus discovery and filtering by operator and service class (Fix 7: Routes destination filters saved routes by from/to, bus name/fleet, operator, service class and user-entered usual departure window)
- [x] Corridor builder with full ordered intermediate stops (not just origin and destination)
- [ ] Manual stop addition, editing, reordering, and stand/hub code rules (codes only on stands/hubs, never on passing stops)
- [x] Bus/transport metadata management decoupled from a single corridor (Fix 7: saved buses can be added, edited, attached to multiple routes and detached from one route via `bus_routes`)
- [ ] Friendly offline, empty-result, and retry states (Routes and bus sheets have honest empty/no-match states; full device verification pending)

#### Live Trip Tracking & Timeline
- [ ] Vertical stop-by-stop timeline showing passed, current, and upcoming stops with baseline vs. predicted times
- [ ] Live telemetry bar with speed, state labels, moving/dwell/traffic timers, pause/resume, and start/stop
- [ ] Persistent ongoing notification with pause/resume and stop actions synced to the app
- [ ] Compass/bearing view relative to the next stop or travel direction
- [ ] Arrival confirmation prompts and edge-case recovery for GPS loss or interruptions

#### History, Analytics & Preferences
- [ ] Commute history list with route/bus context and empty state
- [ ] Trip summary/detail view with moving, dwell, and traffic breakdowns, speed stats, and per-stop logs
- [ ] History-aware ETA adjustments alongside cold-start baseline estimates
- [ ] Theme switching, stop/halt sensitivity settings, profile/local-only info, and developer diagnostics

#### OpenStreetMap / Overpass Reference Note
- [x] Mastering OpenStreetMap with Overpass turbo: diagnose why intermediate bus stops are missing from route fetches.

## Fixed

- **Fix 8 opt-in automatic bus-journey suggestions**: Added an off-by-default opt-in preference in Settings with a clear explanation, permission flow (activity recognition, foreground location, background location via app-info guidance on Android 11+) and Delete detection data action. While enabled, Play Services Activity Recognition transitions are registered with PendingIntent callbacks; location checks (balanced power, ~20 s interval, 25 m distance, 45-minute hard cap) start only after an in-vehicle transition and stop on vehicle exit, timeout, disable or missing permissions. Added a pure-Java `JourneyDetectionEngine` that rejects missing in-vehicle evidence, walking-dominant windows, short/weak movement, off-route or opposite-direction travel, implausibly fast/unrelated vehicles, weak endpoint matches and low-confidence matches (`MIN_CONFIDENCE = 0.65`) using saved route polylines and mapped stops. Pending suggestions are stored in a new local-only `journey_suggestions` Room table via non-destructive `MIGRATION_5_6` (database v6, schema `6.json`); the Home screen shows route, time range, origin/destination, average speed, confidence and explanation with Confirm, Not a bus, Dismiss and Disable suggestions actions. Confirming inserts a completed trip (using a linked bus only when exactly one bus is linked, otherwise a manual-entry fallback kept out of ETA/schedule learning), while rejected/dismissed suggestions never enter trip history or ETA learning. Added `JourneyDetectionEngineTest` unit tests and instrumentation `migration5To6AddsJourneySuggestionsTable`; host build, unit tests, instrumentation and device verification are pending developer run.
- **Fix 7 saved-route, bus and schedule discovery**: Added the Routes bottom-navigation destination with saved-route cards, empty/no-match states and Add Route action (Home saved-route cards and empty behaviour preserved). Added local discovery filters for from/to stops or route name, linked bus name/fleet registration, operator, service class and user-entered usual departure within a 60-minute window (midnight-safe); bus-specific filters exclude routes without a matching linked bus. Extended bus management with a per-route Buses sheet to list saved buses, attach/detach the current route link, add a new bus, and edit an existing bus with multi-route chip selection over the existing `bus_routes` table without a new join table or schema migration; `BusRouteRepository` transactionally syncs links, preserves bus IDs on edit, and leaves other route links untouched. Added honest schedule evidence distinguishing user-entered usual departure, learned pattern only after at least three valid completed non-manual/non-synthetic trips with valid observed logs, predicted departure from learned evidence only, and explicit "verified timetable unavailable"; the opt-in seed catalogue remains non-live and the app still starts empty. Added pure-Java `RouteDiscoveryTest`, `ScheduleEvidenceTest`, `BusRouteLinkRulesTest`, instrumentation `BusRouteRepositoryTest`, and replacement of user-facing "corridor" wording with "Route" without renaming Java classes/tables/IDs. Host build/unit tests, instrumentation and device verification pending developer run.
- **Fix 1 follow-up #3 superseded (arrival confirmation)**: Reaching the destination no longer auto-completes the trip after 15 seconds inside the radius. Fix 6 requires sustained stationary evidence (~30 s) at the destination before entering `ARRIVAL_PENDING` and then explicit user confirmation (or a future real vehicle-exit signal). The remaining ActivityRecognition/vehicle-exit gap is tracked under Fix 6 follow-up checks.
- **Fix 1 follow-up #4 superseded (dwell and traffic classification)**: Excess stationary time at a stop is no longer classified as traffic delay; it becomes `UNEXPECTED_HALT` (with boarding dwell limited to expected dwell plus grace). Low-speed/stationary GPS no longer infers confirmed traffic: sustained slow movement outside approach is a `CREEPING_CONGESTION` estimate only, and `TRAFFIC_BLOCK` requires trustworthy external `TrafficEvidence`. Learned stop-specific dwell and live traffic-feed integration remain open under Fix 6 follow-up checks.
- **Fix 1 follow-up #9 superseded (movement/location verification implementation)**: Fixes 5–6 implemented verified `WAITING_AT_ORIGIN → ACTIVE → COMPLETED` lifecycle handling, observed departure/arrival timestamps, baseline vs live ETA updates, GPS gap re-anchoring, pause/resume anchoring, off-route/route-rejoin handling and telemetry sampling in code. On-device/mock-location verification of these flows remains pending under Fix 6 follow-up checks.
- **Fix 6 reliable live tracking and stop-state engine**: Added a stateful progressive `RouteMatcher` (bounded forward/backward window, rejects backward noise and implausibly large jumps, controlled recovery for loops/long jumps/rejoin, accuracy-aware off-route threshold), a `GpsFixFilter` (rejects invalid coordinates, stale/future fixes, missing/low accuracy, duplicate/out-of-order timestamps, impossible speed spikes and sudden jumps; detects signal-loss gaps via gap reset), separated motion states (`WAITING, MOVING, APPROACHING_STOP, BOARDING_DWELL, CREEPING_CONGESTION, UNEXPECTED_HALT, TRAFFIC_BLOCK, ARRIVAL_PENDING, ARRIVED`), time-aware dwell/halt classification (brief pauses ignored; excess stop dwell without evidence is not relabelled traffic; confirmed traffic and `TRAFFIC_BLOCK` only with trustworthy external `TrafficEvidence`; sustained slow movement outside approach is a congestion estimate only), destination arrival requiring sustained stationary evidence plus vehicle-exit or explicit user confirmation, extended `LiveSnapshot`/`LiveStopSnapshot` (route position, progress, distance to next stop, travelled/remaining distance, bearing, per-stop status and observed/inferred timing), stop log fields (segment delay estimate, segment unexpected halt, dwell, passage-inferred flag, timing source) with dedup and legacy constructor compatibility, Room migration 4→5 (`MIGRATION_4_5`, schema `5.json`) for the new totals/fields, timeline updates (new state labels, arrival-confirmation button, no false traffic banner or live stopwatch presentation), and rewritten `TrafficAndHaltAnalyzerTest` plus new `RouteMatcherTest` and `GpsFixFilterTest`. Host build/unit tests and device/mock-location verification pending developer run.
- **Fix 5 evidence-based boarding, route verification and mid-route join**: Live tracking now starts in `PENDING_LOCATION_VERIFICATION` with no optimistic `MOVING` state, speed, timers, stop progress or ETA anchor; only fresh fixes with usable accuracy are considered. The first valid fix is classified against mapped stops and route geometry as origin, recognised intermediate stop, elsewhere along the route, outside the corridor, opposite direction or invalid; off-route/elsewhere/opposite-direction cancels the pending trip (excluded from completed history) and shows the exact off-route notice with retry available. At origin or a recognised intermediate stop the trip enters the existing waiting statuses, records stand/boarding stop and stand-reached time, and waits without running the traffic/halt analyzer or timers. Departure becomes `ACTIVE` only after sustained, forward, direction-consistent movement over the configurable minimum duration (default 20 s: speed ≥8 km/h, ≥50 m displacement, ≥60 m along-route progress) or manual fallback confirmation; walking around the stand never activates tracking. Origin departure sets `observedOriginDepartureMillis`; intermediate boarding sets `actualBoardingMillis` and `inferredOriginDepartureMillis` from the stop baseline offset, rebinds baseline/live predictions to the confirmed reference, and resolves the stop index from verified position while preserving unmapped stops in order. Unmapped stops (`hasCoordinates=false`) never participate in geo-matching; stop index no longer defaults to 0 before verification. Added pure-Java `BoardingVerifier` and unit tests for all four scenarios, stale/low-accuracy rejection, destination rejection, opposite direction, unmapped-stop exclusion, walking rejection, minimum duration and backward reset. Host build/unit tests and device/mock-location verification pending developer run.
- **Fix 4 service-class ETA presentation and history validation**: Saved-route cards no longer show raw OSRM driving duration as a bus journey time; they show a service-class estimate (`~min (Class)`) only when exactly one attached bus class is known and ordered stop baseline offsets/distances are valid, otherwise distance with an honest not-selected or multiple-class state. Raw OSRM fields remain map-baseline inputs with clarified source comments; all six `ServiceClassProfile` factors/dwells and the `EtaPredictionEngine.predict()` formula are unchanged. Historical learning keeps completed-trip/synthetic filtering and now also excludes manual entries, manually edited stop logs, and observations outside the departure-to-completion window (negative pre-departure elapsed is rejected instead of clamped to 0). Added unit tests for service-class factor preservation (34.11 min raw driving -> ~55 min ORD running), per-stop baseline/dwell coherence, route estimate vs destination baseline, insufficient-history fallback, baseline preservation under live delay/history, and historical observation validation. Host build/unit tests and device verification pending developer run.
- **Fix 3 manual-stop placement, ordered-stop controls and route editing**: Added explicit place-search selection for manual stops with corridor projection/off-route (>120 m) rejection, order-conflict checks against neighbors, and no midpoint/endpoint/0,0 coordinate fallback. Unresolved stops stay `hasCoordinates=false` with `0.0` placeholders and are never snapped or treated as real coordinates. Added complete ordered-stop controls (add at position, edit name/type/code/location, remove, drag handle plus move up/down) with sequence/distance/projection/baseline-offset recalculation using the existing model. Added saved-route edit entry from Home, loading existing route and ordered `route_stops` into the editor, and transactional persistence that preserves route IDs, other routes, buses, trips, stop logs and telemetry; shared/referenced stops are cloned rather than mutating global stops, and removed stops are never deleted. PASSING_STOP codes are normalized to null in domain constructors and save logic, legacy rows are normalized in Room migration 3→4, and SQLite triggers reject future PASSING_STOP codes; `stop_time_logs` gains nullable stop name/code/type snapshot columns for new logs. Host `assembleDebug` and all 66 unit tests pass, instrumentation test sources compile, and Room schema `4.json` is exported; full manual device verification of the new flows remains pending.
- **Fix 2 Overpass retrieval repair**: Corrected the Overpass bounding box to South,West,North,East; removed unrelated bus-route relations from stop discovery; expanded stop-area relation members; added private.coffee as the migratable built-in default; preserved custom endpoints; added Overpass-specific timeouts, typed HTTP/status handling, transient backoff and OSRM waypoint snap validation.
- **Two-stage OSM stop discovery (FIX 2)**: Primary discovery requests only explicitly tagged stop nodes and ways. A separate query fetches stop-area relations and only their relevant stop/platform members; relation centroids and unrelated member nodes are not candidates.
- **Typed Overpass failure handling (FIX 2)**: Overpass transport/parse failures (offline, timeout, rate limit, server error, malformed JSON, missing elements) are returned as typed `MapResult` errors (`TIMEOUT`, `INVALID_RESPONSE`, etc.) instead of being silently swallowed into an empty stop list.
- **Overpass remarks and partial enrichment (FIX 2)**: HTTP 200 JSON remarks retain a sanitized, bounded reason and HTTP code; timeout, memory exhaustion and server/database failures are distinguished. Failed relation enrichment keeps primary stops and exposes a warning; failed primary discovery remains a failure. HTTP error details are sanitized and retain the HTTP status.
- **Overpass diagnostics (FIX 2)**: Verbose logs identify query stage, endpoint host, HTTP status, content type, sanitized diagnostics, response element/member counts, parsed candidates, route-matched stops and final ordered stops without logging full queries.
- **Route-geometry stop matching (FIX 2)**: New `RouteStopMatcher` deduplicates candidate representations (35m), snaps candidates to the route polyline, rejects candidates farther than 120m from the route, orders accepted stops by route progress, merges duplicate representations, preserves original OSM coordinates, and only synthesizes origin/destination entries when no OSM stop lies within 150m of them.
- **Corridor stop-query error propagation (FIX 2)**: `fetchCorridorRoute` propagates stop-query typed failures; a route with no intermediate stops can only be saved after an explicit informed confirmation in `AddCorridorActivity`.
- **Route/stop classification & code rules**: PASSING_STOP never receives a stop code; STAND/MAJOR_HUB may receive one.
- **Stop labels and corridor de-duplication follow-up**: OSM name variants (including Malayalam) are used; unnamed relation members inherit a stop-area name, and unnamed stops no longer expose OSM numeric IDs in their visible label. Corridor candidates deduplicate exact OSM refs and same-named representations within 12m; route-progress proximity alone no longer drops distinct same-progress stops.
- **Unit tests (FIX 2)**: `RouteStopMatcherTest` covers ordering by route progress, duplicate merging, far-candidate rejection, endpoint handling and synthetic endpoints when no candidates exist.
- **Offline saved-route workflow (FIX 2)**: Added the seed parser, saveability checks for complete route geometry and mapped endpoints, offline route picker, stop preview, and presentation-only main/passing-stop visibility. Unmapped intermediate stops remain ordered and visibly unresolved; the builder validates duplicate places and does not invent coordinates.
- **Mapped route seed and partial stops**: Generated all 11 directional routes with complete route geometry. Of 430 route-stop entries, 420 have selected coordinates and 10 remain explicitly unmapped; missing intermediate coordinates no longer prevent saving when endpoints and geometry are available. Generated stops retain coordinate quality and route-geometry conflict status.
- **Offline route asset loading regression**: Interpolated baseline offsets for unmapped stops are rounded to integer seconds, matching the runtime parser's `Long` field. The earlier regenerated asset passed the on-device parser/saveability test; the latest coordinate-only regeneration is host-validated and build-compiled but has not been reinstalled on the phone.
- **User-supplied route-coordinate follow-up**: Updated the North Paravur Private Bus Stand to the confirmed Mini Civil Station location and replaced Chendamangalam Junction with the supplied OSM bus-stop node; both now align within 7 m of generated geometry. Added provisional, visibly approximate Kuruppampady Junction and Nellikuzhi Canal anchors. The prior North Paravur stand/Civil Station conflict is resolved.

### Current FIX 2 verification limitations (non-UI)

- Live primary query using the supplied Aluva bbox returned HTTP 200 JSON from `overpass.private.coffee`: 572 raw elements, 175,903 response bytes, about 2.7 seconds. This request completed before the endpoint began returning unreadable/empty responses on a later repeat. Parsed candidate count was not captured from that live response.
- The exact stage-B relation-enrichment query on `overpass.private.coffee` returned HTTP 200 `text/html`, with the sanitized server remark `runtime error: open64: 2 No such file or directory /opt/osm/db//osm3s_osm_base Unix_Socket::7`. This is a server/database failure, not evidence that the QL is invalid. No relation count, expanded-member count, matched-stop count, or final ordered Aluva preview can be claimed from this failed stage.
- Attempts to verify stage B elsewhere were inconclusive: `overpass-api.de` returned HTTP 502 because its query workers were at capacity; `overpass.kumi.systems` returned the same database/socket failure; `overpass.nchc.org.tw` could not resolve in this environment. Live syntax/semantics and Aluva relation enrichment remain unverified.
- Local mock regression tests cover successful separate stages and HTTP 200 enrichment remarks. The `0.2.1-alpha` debug app was installed and launched on the connected POCO M2 Pro; `MainActivity` remained foregrounded and no RunTime process crash was logged.
- The Room 2→3 instrumentation migration test passed on the POCO M2 Pro using a separate temporary SQLite fixture; the fixture is deleted after the test. The normal debug app was reinstalled and launched afterward.
- The prior app package was absent after an earlier blocked instrumentation install attempt. Its previous local database/data could not be inspected, so preservation of that pre-existing device data remains unverified.
- No live stop-code values were available to verify against; codes continue to be suggested from names via `GeoMath.suggestStopCode`.

### Offline saved-route data limitations

- Five unique Aluva–Kothamangalam stop names remain unmapped (10 directional entries): Onnam Mile, Vaidyasala, Kuruppampady Hospital, Millupady, and Thangalam. User-supplied locality/POI hints for Onnam Mile, Vaidyasala, Thangalam, and Millupady were not selected because they are too approximate, conflict with stop order/route geometry, or refer to a different corridor.
- Three selected pins remain more than 120 m from generated geometry on Cherai → High Court via Vypin: Panikkaru Padi (493 m), Government School Pady (767 m), and Vypin (973 m). The supplied Puthuvype locality estimate is not an exact curb and is farther from the path; Vypin's outbound route-order/geometry mismatch remains. The current pins are marked for confirmation.
- Kuruppampady Junction and Kanalpalam now have provisional approximate anchors, but their exact bus-stop curbs still require confirmation. The new points are used in both directions; the hospital remains unmapped.
- Additional approximate selections remain unverified, including the Kothamangalam Private Bus Stand entrance and Palakkattuthazham curb. See `tools/route_coordinate_review.md` and `tools/route_seed_review.md` for source alternatives, route counts, and per-stop evidence.
