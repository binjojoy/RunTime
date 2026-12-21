# RunTime bus-stop mapping package

Generated: 20 December 2026  
Region: Cherai, North Paravur, Vypin, Aluva, Perumbavoor, Kuruppampady and Kothamangalam, Kerala.

## What's included

- `runtime_stop_coordinates.csv` — one row per unique stop, with latitude/longitude, coordinate quality, notes, source page, and Google Maps pin/search link.
- `runtime_route_stops.csv` — every requested route in travel order, with the corresponding stop coordinates and per-stop Google Maps link.
- `runtime_routes.json` — structured route definitions, stop records, and Google Maps route segments; useful for application import or transformation.
- `runtime_stop_coordinates.json` — full stop registry as JSON.
- `runtime_stops.geojson` — GeoJSON FeatureCollection for the 139 stops with coordinates. Import into QGIS, geojson.io, or another GIS viewer.
- `runtime_google_maps_routes.md` — Google Maps direction links for route verification, split into consecutive segments to preserve stop order.
- `build_runtime_routes.py` — script used to generate the CSV, JSON, GeoJSON and route-link files.

## Coverage

There are 146 unique stop records across 11 route directions. Coordinates are present for 139 stops; 7 are deliberately left `null` because I could not safely distinguish the correct stop from nearby or same-name locations. The 11 route directions have 50 Google Maps direction segments in total.

The seven unresolved stops are:

1. Onnam Mile — Perumbavoor section. The easily found `Onnam Mile` result is in Kothamangalam, so it was not reused.
2. Vaidyasala — Kuruppampady / Perumbavoor section.
3. Kuruppampady Junction — distinct from Kuruppampady Bus Stand.
4. Kuruppampady Hospital — exact bus-stop point not distinguished from the nearby hospital/other stop pins.
5. Millupady — Kuruppampady / Odakkali section; same-name `Millupady` records elsewhere in Paravur are not the right stop.
6. Kanalpalam — Kothamangalam section; search results include unrelated places with the same name.
7. Thangalam — Kothamangalam section; the private bus stand is separately mapped, but the adjacent named stop was not uniquely identified.

For unresolved records, latitude/longitude are blank, and the Google Maps link uses a name + locality search instead of a fabricated pin.

## Coordinate status definitions

- `mapped_bus_stop`: an OpenStreetMap `highway=bus_stop` / public transport platform or stop-position record. These are the strongest point matches in this package.
- `mapped_bus_station`: a mapped bus-station / terminal feature, rather than a roadside stop.
- `gtfs_map_anchor`: a public-transit feed's stop/map-centre coordinate (BusMaps or Transitland). Treat it as a stop-area anchor; it may not identify the exact curb or direction-specific platform.
- `multiple_platform_candidate`: a stop name has multiple nearby directional/platform nodes. One candidate is supplied and alternatives are listed in `coordinate_alternatives`; confirm which side the bus uses.
- `candidate_match`: a plausible stop-name/location match, but naming or platform identity is not conclusive.
- `approximate_poi_anchor`, `approximate_locality_anchor`, `approximate_anchor`: a nearby school, junction, building, locality, or geotag anchor was used because a distinct bus-stop node was not available. These are not exact bus-stop poles.
- `unresolved`: no coordinate supplied. Use the Google Maps name-search link for manual identification.

**Do not treat every coordinate as equally accurate.** Filter on `coordinate_status` before using points for geofencing, arrival detection, or automatic snapping. Prefer `mapped_bus_stop`; manually review platform candidates and all approximate/candidate anchors.

## Google Maps links

The per-stop Google Maps links use coordinate pins wherever coordinates exist. For the unresolved stops they use the stop name and locality. Route links are generated from the ordered stops and split into consecutive segments of up to 10 total locations, with adjacent segments overlapping at their join. This keeps the waypoints reviewable and avoids relying on a single very long directions URL.

Google Maps Directions links use **driving mode** as a visual road check. Google Maps may choose a different path, optimise around road restrictions, or fail to honour every stop exactly. It is not a bus-route geometry source and does not prove a bus halts at every named point. Inspect each pin and segment before accepting a route in RunTime.

## Source and accuracy note

This package is **not a Google Maps Places/Geocoding API export**. I could not query Google's internal geocoding database directly from this session. Coordinates were resolved from public OpenStreetMap-based Mapcarta bus-stop/terminal records and public transit-feed map anchors (BusMaps / Transitland); a small subset uses clearly flagged nearby POI or locality anchors. Google Maps links are included so you can inspect the exact coordinate or search the remaining names in Google Maps.

Publicly listed route data also varies by provider and bus class. Some listed intermediate points are mapped stops on a corridor, not proof that every Ordinary/LS/FP/SF service halts at each one. Route stop order was preserved from the lists supplied for this task, with reverse routes reversed as requested.

Relevant reference sources include:

- Mapcarta / OpenStreetMap records for Cherai, Vypin, Aluva, Perumbavoor, Kothamangalam and the individual stop nodes. Mapcarta pages identify the underlying OSM feature type and node/way IDs.
- BusMaps public transit-feed pages for the Aluva–Perumbavoor route and its stops (including M.E.S and Porokotta), and for the Aluva / North Paravur corridor.
- Transitland stop page for Zeenath Junction and its mapped transit location.
- FISAT Route 16 published stop sequence (29 August 2024) for the Kothamangalam–Perumbavoor side of the Kuruppampady corridor.

OpenStreetMap data attribution: © OpenStreetMap contributors, licensed under the Open Database Licence (ODbL). Public transit-feed pages have their own provider/source terms. Keep this attribution with any redistributed OSM-derived data.
