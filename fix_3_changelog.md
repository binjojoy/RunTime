# Fix 3 work log

This records the work completed for Fix 3, closing the Fixes 1–3 milestone on `0.2.1-alpha` / version code 3. The next milestone is `0.2.2-alpha` / version code 4 for Fix 4.

## Manual-stop placement and validation

- Manual stops now require choosing a real place from place search instead of inventing a midpoint, copying an endpoint, or falling back to `0, 0`.
- The chosen place is projected onto the routed corridor polyline, with its real coordinates stored on the stop and its projection used for distance from origin and baseline offset.
- Invalid coordinates, off-route places beyond the 120 m limit, and positions conflicting with neighboring stops are rejected with explicit messages.
- Stops without mapped coordinates remain explicitly unmapped (`hasCoordinates = false`), keep their `0.0` placeholder values, and never enter projection, distance, baseline or snapping calculations.

## Ordered-stop controls and saved-route editing

- Added insertion at a chosen position, editing name/type/code/location, removal, and reordering using both drag handles and Up/Down controls.
- Sequence numbers, cumulative distance from origin, projection, and map baseline offsets are recalculated using the existing route model after stop changes.
- A route requires at least two stops, unique stop IDs, names, valid mapped coordinates, and mapped endpoints before saving.
- Added an Edit action on saved route cards on Home. Editing loads the existing route and ordered `route_stops` into the corridor editor and saves back to the same route ID.
- Saved-route persistence is transactional through `CorridorSaveRepository`: it updates only the edited route's stops, preserves the route ID, other routes, bus links, trips, stop logs and telemetry, clones shared/referenced stops before changing them, and never deletes global stop rows when a stop is removed from a route.
- Offline routes with unresolved stops can be loaded into the editor with those stops explicitly unmapped; resolving them uses the same real-place validation.

## Stop-code rules and non-destructive migration

- Added canonical domain rules: only `STAND` and `MAJOR_HUB` stops may have a stop code; `PASSING_STOP` always stores `null`. Non-blank codes are trimmed and upper-cased.
- Added Room migration 3→4: normalizes legacy `PASSING_STOP` codes to `NULL`, adds nullable stop name/code/type snapshot columns to `stop_time_logs`, and installs triggers that reject inserts or updates giving a `PASSING_STOP` a non-null code. New databases install the same triggers.
- New trip stop logs store the stop label snapshot while existing logs remain untouched and fall back to the live stop row when snapshot columns are null.

## Verification recorded

- `.\gradlew.bat assembleDebug testDebugUnitTest` passed: 66 unit tests, 0 failures.
- `.\gradlew.bat compileDebugAndroidTestJavaWithJavac` passed, including the extended migration test and new repository test.
- Room schema `app/schemas/com.titandev.runtime.data.local.AppDatabase/4.json` was generated and included.
- New unit tests: `ManualStopPlacementTest`, `RouteStopOrderTest`, `StopCodeRulesTest`, plus `SavedRouteSeedTest` coverage.
- New/extended instrumentation tests: `CorridorSaveRepositoryTest` and 3→4 coverage in `DatabaseMigrationsTest`.
- The debug APK was installed on the phone, and a stationary manual verification checklist was provided. Complete device results, `connectedDebugAndroidTest`, and live GPS/travel checks were not recorded before this release.

## Known limitations

- Saved-route editing preserves the existing route name; it does not offer route renaming.
- There is no guard preventing editing a saved route while a trip on that route is active.
- Stop-code rules do not enforce uniqueness across stops or validate against a fixed code list.
- Live OSM place-search/device behavior and connected instrumentation tests remain to be verified separately; local mock-server tests are not proof of live OSM availability.
