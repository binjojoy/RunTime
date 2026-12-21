# Fix 2 work log

This records the work completed after the original Fix 2 prompt, including later follow-ups. The work stayed on `0.2.1-alpha` / version code 3. It includes both the original corridor-discovery work and a separate offline saved-route feature that was added during follow-up work.

## Corridor discovery and Overpass reliability

- Corrected corridor bounding-box ordering and checked OSRM waypoint snaps before using the generated road path.
- Reworked stop discovery to keep explicitly tagged bus stops, platforms, stop positions and bus stations, and to separately enrich them with relevant stop-area members. Expanded relation nodes are not automatically treated as bus stops; original OSM references, tags and coordinates are retained.
- Added typed handling for network, timeout, HTTP, malformed-response and Overpass runtime errors. HTTP status and sanitized server remarks are retained; HTTP 406 is not mistaken for malformed JSON, and transient failures use bounded retries.
- Made relation enrichment best-effort: if it fails after primary stop discovery, keep the primary candidates and report the enrichment warning. A failed primary query is still an error, not a successful empty result.
- Added bounded diagnostic logging for the endpoint host, query stage, HTTP/content type, parse outcome and matched-stop counts, without logging full queries or unbounded response bodies.
- Matched candidates to the OSRM route geometry, ordered them by progress, filtered distant candidates, and improved duplicate handling so multiple representations of the same stop are merged without dropping distinct stops merely because they share route progress.
- Improved names using OSM and stop-area labels, including Malayalam names; unnamed stops no longer show generated/hash-like identifiers. Preserved the stop-code rule: passing stops have no code, while stands/hubs may have one.
- Kept corridor creation informed when no usable intermediate stops are found rather than silently presenting a failed lookup as success.

## Additional feature: offline saved routes

This feature was added during the Fix 2 follow-ups and goes beyond the original corridor-discovery idea. These routes are packaged app data and do not depend on Overpass at runtime.

- Added an offline route selector and stop preview to corridor creation, plus timeline presentation that distinguishes main stops from passing stops.
- Added a route-seed reader and generation/reconciliation tools. The supplied route lists, user-provided coordinates, coordinate-source data and cached OSRM road geometries are used to produce the bundled `saved_routes.json` asset and review reports.
- Added 11 directional routes:
  - Cherai–North Paravur via KSRTC Bus Station; Cherai–North Paravur via Municipal Junction; and the reverse of the Municipal Junction route.
  - Cherai–High Court via Vypin and its reverse; Cherai–High Court without the Vypin detour and its reverse.
  - Aluva–North Paravur via KSRTC Bus Stand and its reverse.
  - Aluva–Kothamangalam and Kothamangalam–Aluva.
- Kept route stops in their supplied order, incorporated the explicitly requested route/name edits, and rejected repeated places within a route instead of creating duplicate stop identities.
- Stored coordinate availability and quality. Routes can still be saved when intermediate stops are unmapped, as long as endpoints and route geometry are available; unmapped stops remain in order and are marked as unmapped rather than given invented coordinates.
- Added a non-destructive Room 2→3 migration that records whether a stop has coordinates and the coordinate status. Existing stop coordinates are preserved and treated as mapped.
- Fixed offline route loading when an interpolated baseline offset was fractional by emitting integer-second offsets accepted by the app parser.

## Route data and current limitations

- The bundled set contains 430 directional route-stop entries: 420 have selected coordinates and 10 remain unmapped (five distinct stop names, appearing in both directions on the Aluva–Kothamangalam routes): Onnam Mile, Vaidyasala, Kuruppampady Hospital, Millupady and Thangalam.
- Some selected points are approximate, and three points on the outbound Cherai–High Court via Vypin route remain flagged as more than 120 m from the generated path: Panikkaru Padi, Government School Pady and Vypin. These locations need confirmation before relying on live stop detection.
- The selected coordinates and unresolved items are documented in `tools/route_coordinate_review.md` and `tools/route_seed_review.md`; route inputs and generator support are under `tools/route_sources/` and `tools/`.
- The `0.2.1-alpha` app was installed and launched on the connected phone during earlier checks, and the Room 2→3 migration instrumentation test passed on-device using a temporary fixture. The latest coordinate-only asset update was host-validated and built, but was not reinstalled for a final phone check.
- Live Overpass relation enrichment is not confirmed working end-to-end: the tested endpoint returned a server/database socket error, and alternate endpoints were unavailable or overloaded. Local mock tests cover the separate query stages and failure behavior; do not treat this as proof that the live endpoint is fixed.

## Verification recorded during the work

- Unit tests and `assembleDebug` passed at multiple checkpoints; route-generation tests also validated the bundled route data and the missing-coordinate cases.
- Added regression coverage for Overpass parsing/matching, route seeding, duplicate handling, coordinate-less stops, timeline stop visibility, and the Room migration.
- Device verification was partial as noted above. The final live Aluva corridor enrichment result, the latest coordinate asset on-device, and real GPS movement behavior remain unverified.

## Main areas changed

- Android: map result/provider and route matching; corridor creation and stop preview; route seed loading; timeline stop display; stop coordinate metadata and Room migration.
- Tests: map/route matching and seed tests, timeline visibility tests, asset checks and migration instrumentation test.
- Route tooling/data: route source lists, coordinate reconciliation inputs/reports, cached OSRM geometry, seed builder, local mock server and mock-testing instructions.
- Checkpointing: `not_fixed.md` was updated to separate verified changes from outstanding issues.
