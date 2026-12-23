---
name: runtime-room-osm
description: "Implements RunTime local-only persistence with Room 2.8.5 (annotationProcessor), domain enums, and OkHttp/Gson OSM clients (Nominatim, OSRM, Overpass). Do not use for XML layout styling or visual icon creation."
---

# RunTime Room & OSM Data Skill

## Local-Only Room 2.8.5 Persistence
- Pin **Room 2.8.5** with `annotationProcessor` in pure Java 17. Never use Room 3.x or Kotlin/KSP codegen.
- Keep RunTime 100% local-only throughout development: zero cloud backend, zero login, zero Firebase/Supabase, zero telemetry SDKs.
- **Empty first launch**: Never pre-populate routes, buses, stops, or journeys in the database or `RoomDatabase.Callback`. The app starts with 0 routes, 0 buses, and 0 journeys.

## Domain Model Rules
- **Operator enum** (decoupled from service class): `KSRTC`, `PRIVATE`, `OTHER`.
- **ServiceClass enum** (exact 6 types):
  - `ORD` (Ordinary: all passing stops, cruise factor `0.62`, default dwell `25s`)
  - `FSLS` (Fare Stage Limited Stop: main/fare-stage stops, cruise factor `0.72`, dwell `45s`)
  - `LS` (Limited Stop: skips minor stops, cruise factor `0.75`, dwell `40s`)
  - `FP` (Fast Passenger: major/key stops only, cruise factor `0.82`, dwell `90s` on stands)
  - `TT` (Town to Town: hub-to-hub brisk service, cruise factor `0.78`, dwell `30s`)
  - `SF` (Super Fast: express stands only, cruise factor `0.88`, dwell `120s` on hubs)
- **StopType enum**: `STAND`, `MAJOR_HUB`, `PASSING_STOP`.
  - `STAND` and `MAJOR_HUB` support an optional editable `stopCode` (for compact headers like `"AWY -> KDLM"`).
  - `PASSING_STOP` must keep `stopCode = null` and always render its full name.

## Dynamic Mapping Clients (`OkHttp 5.5.1` + `Gson 2.15.0`)
- **Nominatim**: Enforce `>= 1100ms` spacing between requests and send a custom `User-Agent` identifying `RunTime`.
- **OSRM**: Pass coordinates in `lon,lat` order and decode `polyline5` geometry into route points.
- **Overpass**: Use a configurable endpoint URL, deduplicate stops within `35m`, and snap stops to route geometry within a `120m` threshold.
