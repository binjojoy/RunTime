# Saved route seed review

Generated from the supplied route text and cached OSM data. No route or stop
coordinates were invented. Unmapped stops remain in order without fabricated pins;
corridors can be saved when both endpoints and route geometry are available.

- Cached OSM files: none
- Raw OSM elements: 0
- Named stop candidates loaded: 0
- Directional routes: 11
- Saveable routes: 11
- Directional route-stop entries: 430; coordinates assigned: 416; unmapped: 14; route-geometry conflicts (>120 m): 4
- OSM attribution: © OpenStreetMap contributors (ODbL)

## Cherai Dispensary → North Paravur Private Bus Stand (via KSRTC Bus Station) (`cherai_np_via_ksrtc`)

- Route-scoped OSM caches: none
- Stops: 15; coordinates assigned: 15; unmapped: 0; coordinate quality: approximate_anchor 1, gtfs_map_anchor 1, location_conflict 1, mapped_bus_stop 9, multiple_platform_candidate 2, route_geometry_conflict 1
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- Review: Coordinate pins more than 120 m from the generated path: Chendamangalam Junction (556 m). Review these before relying on live stop detection.
- OSRM car baseline: 10.399 km, 885 sec

## Cherai Dispensary → North Paravur Private Bus Stand (via Municipal Junction) (`cherai_np_via_municipal`)

- Route-scoped OSM caches: none
- Stops: 15; coordinates assigned: 15; unmapped: 0; coordinate quality: approximate_anchor 1, gtfs_map_anchor 3, location_conflict 1, mapped_bus_stop 8, multiple_platform_candidate 2
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- OSRM car baseline: 8.579 km, 714 sec

## North Paravur Private Bus Stand → Cherai Dispensary (via Municipal Junction) (`np_cherai_via_municipal`)

- Route-scoped OSM caches: none
- Stops: 15; coordinates assigned: 15; unmapped: 0; coordinate quality: approximate_anchor 1, gtfs_map_anchor 3, location_conflict 1, mapped_bus_stop 8, multiple_platform_candidate 2
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- OSRM car baseline: 8.557 km, 704 sec

## Cherai Dispensary → High Court (via Vypin) (`cherai_highcourt_via_vypin`)

- Route-scoped OSM caches: none
- Stops: 57; coordinates assigned: 57; unmapped: 0; coordinate quality: approximate_anchor 1, candidate_match 1, gtfs_map_anchor 8, mapped_bus_stop 32, multiple_platform_candidate 12, route_geometry_conflict 3
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- Review: Coordinate pins more than 120 m from the generated path: Panikkaru Padi (493 m), Government School Pady (767 m), Vypin (1026 m). Review these before relying on live stop detection.
- OSRM car baseline: 30.696 km, 2613 sec

## High Court → Cherai Dispensary (via Vypin) (`highcourt_cherai_via_vypin`)

- Route-scoped OSM caches: none
- Stops: 57; coordinates assigned: 57; unmapped: 0; coordinate quality: approximate_anchor 1, candidate_match 1, gtfs_map_anchor 10, mapped_bus_stop 33, multiple_platform_candidate 12
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- OSRM car baseline: 31.241 km, 2674 sec

## Cherai Dispensary → High Court (without the Vypin detour) (`cherai_highcourt_direct`)

- Route-scoped OSM caches: none
- Stops: 54; coordinates assigned: 54; unmapped: 0; coordinate quality: approximate_anchor 1, candidate_match 1, gtfs_map_anchor 8, mapped_bus_stop 32, multiple_platform_candidate 12
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- OSRM car baseline: 28.172 km, 2401 sec

## High Court → Cherai Dispensary (without the Vypin detour) (`highcourt_cherai_direct`)

- Route-scoped OSM caches: none
- Stops: 54; coordinates assigned: 54; unmapped: 0; coordinate quality: approximate_anchor 1, candidate_match 1, gtfs_map_anchor 8, mapped_bus_stop 32, multiple_platform_candidate 12
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- OSRM car baseline: 28.968 km, 2518 sec

## Aluva KSRTC Stand → North Paravur KSRTC Bus Stand (`aluva_np_ksrtc`)

- Route-scoped OSM caches: none
- Stops: 35; coordinates assigned: 35; unmapped: 0; coordinate quality: approximate_locality_anchor 1, approximate_poi_anchor 1, gtfs_map_anchor 6, mapped_bus_stop 21, multiple_platform_candidate 6
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- OSRM car baseline: 23.266 km, 1969 sec

## North Paravur KSRTC Bus Stand → Aluva KSRTC Stand (`np_aluva_ksrtc`)

- Route-scoped OSM caches: none
- Stops: 35; coordinates assigned: 35; unmapped: 0; coordinate quality: approximate_locality_anchor 1, approximate_poi_anchor 1, gtfs_map_anchor 6, mapped_bus_stop 21, multiple_platform_candidate 6
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- OSRM car baseline: 24.513 km, 2110 sec

## Aluva KSRTC Stand → Kothamangalam Private Bus Stand (`aluva_kothamangalam`)

- Route-scoped OSM caches: none
- Stops: 49; coordinates assigned: 42; unmapped: 7; coordinate quality: approximate_anchor 1, approximate_poi_anchor 5, candidate_match 2, gtfs_map_anchor 3, mapped_bus_station 1, mapped_bus_stop 24, multiple_platform_candidate 6, unresolved 7
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- Review: Kuruppampady progress review pending: one or more of the hospital, junction, or stand locations is unresolved.
- Review: 7 intermediate stop location(s) remain unmapped; their progress and baseline offsets are interpolated between mapped stops.
- OSRM car baseline: 42.627 km, 3453 sec

| Source order | Stop | Resolution | Reason / candidates |
|---:|---|---|---|
| 31 | Onnam Mile | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 34 | Vaidyasala | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 37 | Kuruppampady Hospital | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 38 | Kuruppampady Junction | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 41 | Millupady | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 46 | Kanalpalam | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 48 | Thangalam | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |

## Kothamangalam Private Bus Stand → Aluva KSRTC Stand (`kothamangalam_aluva`)

- Route-scoped OSM caches: none
- Stops: 44; coordinates assigned: 37; unmapped: 7; coordinate quality: approximate_anchor 1, approximate_poi_anchor 5, candidate_match 2, gtfs_map_anchor 3, mapped_bus_station 1, mapped_bus_stop 20, multiple_platform_candidate 5, unresolved 7
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- Review: Kuruppampady progress review pending: one or more of the hospital, junction, or stand locations is unresolved.
- Review: 7 intermediate stop location(s) remain unmapped; their progress and baseline offsets are interpolated between mapped stops.
- OSRM car baseline: 38.017 km, 3006 sec

| Source order | Stop | Resolution | Reason / candidates |
|---:|---|---|---|
| 2 | Thangalam | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 4 | Kanalpalam | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 9 | Millupady | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 12 | Kuruppampady Junction | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 13 | Kuruppampady Hospital | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 16 | Vaidyasala | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 19 | Onnam Mile | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
