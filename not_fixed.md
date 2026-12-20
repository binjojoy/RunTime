# RunTime — Not Fixed / Checkpoint Register

Purpose: track known non-UI gaps and the original `runtime_version_0.2.pdf` missing-functions checklist.
This file is for reference and checkpoint marking only. Do not implement items from this file unless the user explicitly assigns a fix.
After every completed fix, review this file against the current build, add any issues the build still does not fix under `Not fixed`, and move resolved items under `Fixed`.

## Not fixed

### FIX 1 follow-up checks (non-UI)

#### 1. Pre-trip/off-route behaviour is still treated as real trip activity
- [ ] `TrafficAndHaltAnalyzer` runs even while a trip is `PENDING_LOCATION_VERIFICATION`, `WAITING_AT_ORIGIN` or `WAITING_FOR_DEPARTURE`.
- [ ] At home, low speed (`< 3 km/h`) is classified as `TRAFFIC_BLOCK`, adds `trafficSec`, and contributes to ETA delay.
- [ ] There is no guard requiring the user to be active, on-route, or past origin before traffic/dwell timers start.
- [ ] `currentStopIndex` defaults to `0`, so the origin stop (Aluva) can be associated with that false traffic state.
- [ ] Future check: stationary at home before departure must not generate traffic delay, dwell time, or ETA impact.

#### 2. Off-route/noisy GPS still feeds route progress and stop logic
- [ ] `RouteSnapper` returns a nearest stop and snapped progress even when the GPS position is off-route.
- [ ] `offRoute` is calculated and stored, but it does not currently block route-progress updates, stop-presence updates, traffic classification, or ETA calculations.
- [ ] There is no accuracy threshold rejecting low-accuracy GPS fixes before state changes.
- [ ] Future check: being at home or far from the corridor should not advance progress, change the nearest stop, or create stop/traffic events.

#### 3. Recovery is still interruption-only, not true resume
- [ ] Recovery state is persisted with timers, status, speed, distance, last location, and stop index, but on next launch the only choices are:
  - keep as `INTERRUPTED`
  - mark as `CANCELLED` via “Discard”
- [ ] There is no path to restore the saved state into `LiveTrackingService` and continue tracking.
- [ ] `START_NOT_STICKY` means process death does not automatically restart tracking; the user must reopen the app.
- [ ] “Discard” marks the trip `CANCELLED` rather than deleting it; confirm that this is intended.
- [ ] Database fallback only picks the first recoverable trip if multiple unfinished trips exist.
- [ ] Future check: decide whether resume-after-process-death is required, and verify multi-unfinished-trip handling.

#### 4. Live ETA is still a simple delay-adjusted estimate
- [ ] Current live prediction is essentially original expected arrival + accumulated delay.
- [ ] It does not recalculate a fresh ETA from remaining distance, current segment, current speed, remaining stops, or updated road data.
- [ ] Prediction confidence is hard-coded to `0.75` for live GPS adjustment; there is no calibrated confidence model.
- [ ] This is partly deferred to Fix 4 / `0.2.2-alpha`, not a FIX 1 completion item.
- [ ] Future check: keep baseline untouched, but verify realistic remaining-time updates under real movement and delays.

#### 5. Boarding and departure detection is still heuristic
- [ ] A waiting trip becomes `ACTIVE` mainly when speed reaches `8 km/h`.
- [ ] There is no real confirmation that the user boarded a bus or that the moving vehicle is the selected bus/route.
- [ ] Starting far from origin can place the trip into `WAITING_FOR_DEPARTURE` immediately and infer origin departure from baseline offsets.
- [ ] Walking, cycling, or another vehicle near the corridor could trigger active/departure state.
- [ ] Future check: this belongs largely to Fix 5–6 / tracking-state work; test false activation cases.

#### 6. Arrival confirmation has no exit/vehicle-exit check
- [ ] `inVehicleExited` is always passed as `false` to `TrafficAndHaltAnalyzer`; ActivityRecognition exit logic is not integrated.
- [ ] Arrival is confirmed by being inside the destination stop radius and stationary for `15` seconds.
- [ ] A bus stopping near the destination, or the user lingering nearby, can complete the trip without actual disembarking confirmation.
- [ ] Future check: verify false-arrival scenarios and whether ActivityRecognition or another exit signal should be part of arrival confirmation.

#### 7. Dwell and traffic estimation remains generic
- [ ] Expected dwell uses service-class defaults plus a `15` second grace buffer, not actual stop-specific or learned dwell timing.
- [ ] Excess stationary time at stops is classified as traffic delay.
- [ ] Traffic blocks are inferred only from low-speed/stationary GPS, not from real traffic data.
- [ ] Future check: validate stop dwell versus traffic classification at major stops and congested sections.

#### 8. Multi-route bus linking is only partially completed
- [ ] `BusRouteEntity` and `bus_routes` DAO/schema support multiple routes per bus.
- [ ] Corridor save can create a link for a newly created bus.
- [ ] There is still no complete runtime workflow/tests for attaching an existing bus to additional routes, editing links, or verifying multi-route conflict behaviour.
- [ ] Future check: verify schema/DAO operations with one bus linked to multiple routes and ensure HOME/Timeline/ETA/history consumers use the join table consistently.

#### 9. Telemetry lifecycle is incomplete
- [ ] Sampled telemetry is stored, but there is no retention policy, size cap, pruning job, or automatic cleanup.
- [ ] `deleteSamplesForTrip` exists but is not wired into normal cancellation/discard cleanup; cancelled/mock trips can leave telemetry samples behind.
- [ ] Telemetry samples are not yet used by ETA learning or history calculations; they are storage-only.
- [ ] Future check: define retention/cleanup, ensure discard/cancel cleanup if desired, and confirm how telemetry will be consumed.

#### 10. Synthetic/mock data tagging is not end-to-end
- [ ] `isSyntheticDebugData` exists and ETA learning excludes flagged trips.
- [ ] There is no current runtime path that sets the flag to `true`.
- [ ] Mock routes, stops, buses, and trips created through normal mock-server flows are therefore not automatically marked synthetic; cleanup still depends on manual DB backup/restore.
- [ ] Future check: add a reliable debug/test tagging or isolated-profile workflow before relying on automated mock-data cleanup.

#### 11. v1 → v2 migration has not been replayed from a fresh legacy fixture
- [ ] Non-destructive migration code exists and the upgraded device DB showed schema version 2 with valid Room schema identity.
- [ ] It was not re-run from a fresh real v1 dataset in the latest verification pass.
- [ ] Future check: test upgrading from an actual `0.1.0-alpha` database containing:
  - completed and incomplete legacy trips
  - legacy bus-route relationships
  - stop logs
  - existing routes/stops
- [ ] Verify all rows survive and only incomplete legacy trips become `INTERRUPTED`.

#### 12. Movement/location verification remains pending
- [ ] `WAITING_AT_ORIGIN → ACTIVE → COMPLETED`
- [ ] Actual departure/arrival timestamps
- [ ] Baseline versus live ETA updates during movement
- [ ] GPS loss greater than `120s` and resume behavior
- [ ] Pause/resume and rotation during an active trip
- [ ] Manual recovery dialog after force-stop
- [ ] Telemetry sampling during real movement
- [ ] Off-route and route-rejoin behavior
- [ ] Future check: use real travel or a mock-location setup and verify logs, DB rows, timestamps, and telemetry samples on device.

### runtime_version_0.2.pdf — Missing Functions & Features Checklist

Copied from `runtime_version_0.2.pdf` as the original missing-functions baseline. No status audit has been performed against this checklist yet.

#### Onboarding & Entry
- [ ] Splash gate routing to first-run onboarding or main app
- [ ] Welcome/setup screen explaining offline tracking, permissions, and first-use empty states
- [ ] One-time battery/background guidance and app-info shortcut for aggressive OEMs
- [ ] Permission flow handling foreground location, background location, and notifications cleanly

#### Corridor Discovery, Search & Stops
- [ ] Explicit origin/destination search and selectable results
- [ ] Available-bus discovery and filtering by operator and service class
- [x] Corridor builder with full ordered intermediate stops (not just origin and destination)
- [ ] Manual stop addition, editing, reordering, and stand/hub code rules (codes only on stands/hubs, never on passing stops)
- [ ] Bus/transport metadata management decoupled from a single corridor
- [ ] Friendly offline, empty-result, and retry states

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

- **Fix 2 Overpass retrieval repair**: Corrected the Overpass bounding box to South,West,North,East; removed unrelated bus-route relations from stop discovery; expanded stop-area relation members; added private.coffee as the migratable built-in default; preserved custom endpoints; added Overpass-specific timeouts, typed HTTP/status handling, transient backoff and OSRM waypoint snap validation.
- **OSM route discovery & intermediate-stop retrieval (FIX 2)**: Expanded Overpass queries in `OsmMapProvider` to support nodes and ways (`highway=bus_stop`, `public_transport=platform`, `public_transport=stop_position`, `amenity=bus_station`, `highway=platform`); stop-area relations are expanded to member coordinates, while relation centroids and bus-route relations are not treated as stops.
- **Typed Overpass failure handling (FIX 2)**: Overpass transport/parse failures (offline, timeout, rate limit, server error, malformed JSON, missing elements) are returned as typed `MapResult` errors (`TIMEOUT`, `INVALID_RESPONSE`, etc.) instead of being silently swallowed into an empty stop list.
- **Route-geometry stop matching (FIX 2)**: New `RouteStopMatcher` deduplicates candidate representations (35m), snaps candidates to the route polyline, rejects candidates farther than 120m from the route, orders accepted stops by route progress, merges duplicate representations, preserves original OSM coordinates, and only synthesizes origin/destination entries when no OSM stop lies within 150m of them.
- **Corridor stop-query error propagation (FIX 2)**: `fetchCorridorRoute` propagates stop-query typed failures; a route with no intermediate stops can only be saved after an explicit informed confirmation in `AddCorridorActivity`.
- **Route/stop classification & code rules**: PASSING_STOP never receives a stop code; STAND/MAJOR_HUB may receive one.
- **Stop labels and corridor de-duplication follow-up**: OSM name variants (including Malayalam) are used; unnamed relation members inherit a stop-area name, and unnamed stops no longer expose OSM numeric IDs in their visible label. Corridor candidates deduplicate exact OSM refs and same-named representations within 12m; route-progress proximity alone no longer drops distinct same-progress stops.
- **Unit tests (FIX 2)**: `RouteStopMatcherTest` covers ordering by route progress, duplicate merging, far-candidate rejection, endpoint handling and synthetic endpoints when no candidates exist.

### FIX 2 verification limitations (non-UI)

- Live device retest on 2026-12-20 using POCO M2 Pro and build `0.2.1-alpha` (`0611755`) reproduced the failure for the selected Aluva KSRTC → Municipal Bus Stand Thankalam candidates. The initial fetch made three Overpass attempts; all returned HTTP 200 with `text/html` and were classified `SERVER_ERROR` as `Overpass runtime error (HTTP 200)`. Five additional identical responses were logged during later retries. The UI still showed “Map service returned an error. Please retry.” No parseable JSON was received, so raw-element, parsed-stop, matched-stop, and ordered-stop counts are unavailable. No corridor was saved.
- The bounded retry is active but did not resolve this live failure. The captured sanitized diagnostics do not identify the underlying Overpass runtime cause, so the exact Aluva flow remains unfixed and a server-side runtime issue is not yet distinguishable from a query-specific runtime rejection.
- During earlier checks, `overpass.private.coffee` returned HTTP 200 with an HTML/XML runtime error, and `overpass-api.de` returned HTTP 502 (query workers at capacity). The Swiss interpreter returned valid JSON with zero elements for the supplied Kerala bbox; a stable repeatable live Aluva stop count remains unverified.
- The new set-union/member-expansion query was accepted by a live Overpass interpreter using a Zurich test bbox (HTTP 200, JSON, 2,441 raw elements). This verifies QL syntax and output semantics, not OSM coverage for Kerala.
- The local mock OSM flow passed on the attached phone. Fixture counts: 7 raw objects, 3 referenced stop-area members, 5 parsed stop candidates, 5 matched route stops, and 5 final ordered preview stops. The unrelated address-role node and relation centroid were excluded. No mock corridor was saved.
- Stop codes for matched OSM stops are suggested from names via `GeoMath.suggestStopCode`; no live OSM stop-code values were available to verify against.
