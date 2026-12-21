# Saved route seed review

Generated from the supplied route text and cached OSM data. No route or stop
coordinates were invented. Unmapped stops remain in order without fabricated pins;
corridors can be saved when both endpoints and route geometry are available.

- Cached OSM files: none
- Raw OSM elements: 0
- Named stop candidates loaded: 0
- Directional routes: 11
- Saveable routes: 11
- Directional route-stop entries: 430; coordinates assigned: 420; unmapped: 10; route-geometry conflicts (>120 m): 3
- OSM attribution: © OpenStreetMap contributors (ODbL)

## Cherai Dispensary → North Paravur Private Bus Stand (via KSRTC Bus Station) (`cherai_np_via_ksrtc`)

- Route-scoped OSM caches: none
- Stops: 15; coordinates assigned: 15; unmapped: 0; coordinate quality: approximate_anchor 2, gtfs_map_anchor 1, mapped_bus_stop 10, multiple_platform_candidate 2
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- OSRM car baseline: 9.006 km, 782 sec

## Cherai Dispensary → North Paravur Private Bus Stand (via Municipal Junction) (`cherai_np_via_municipal`)

- Route-scoped OSM caches: none
- Stops: 15; coordinates assigned: 15; unmapped: 0; coordinate quality: approximate_anchor 2, gtfs_map_anchor 3, mapped_bus_stop 8, multiple_platform_candidate 2
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- OSRM car baseline: 7.975 km, 659 sec

## North Paravur Private Bus Stand → Cherai Dispensary (via Municipal Junction) (`np_cherai_via_municipal`)

- Route-scoped OSM caches: none
- Stops: 15; coordinates assigned: 15; unmapped: 0; coordinate quality: approximate_anchor 2, gtfs_map_anchor 3, mapped_bus_stop 8, multiple_platform_candidate 2
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- OSRM car baseline: 7.953 km, 653 sec

## Cherai Dispensary → High Court (via Vypin) (`cherai_highcourt_via_vypin`)

- Route-scoped OSM caches: none
- Stops: 57; coordinates assigned: 57; unmapped: 0; coordinate quality: approximate_anchor 1, candidate_match 1, gtfs_map_anchor 8, mapped_bus_stop 32, multiple_platform_candidate 12, route_geometry_conflict 3
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- Review: Coordinate pins more than 120 m from the generated path: Panikkaru Padi (493 m), Government School Pady (767 m), Vypin (973 m). Review these before relying on live stop detection.
- OSRM car baseline: 30.602 km, 2610 sec

## High Court → Cherai Dispensary (via Vypin) (`highcourt_cherai_via_vypin`)

- Route-scoped OSM caches: none
- Stops: 57; coordinates assigned: 57; unmapped: 0; coordinate quality: approximate_anchor 2, candidate_match 1, gtfs_map_anchor 10, mapped_bus_stop 32, multiple_platform_candidate 12
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- OSRM car baseline: 31.146 km, 2671 sec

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
- OSRM car baseline: 22.928 km, 1894 sec

## North Paravur KSRTC Bus Stand → Aluva KSRTC Stand (`np_aluva_ksrtc`)

- Route-scoped OSM caches: none
- Stops: 35; coordinates assigned: 35; unmapped: 0; coordinate quality: approximate_locality_anchor 1, approximate_poi_anchor 1, gtfs_map_anchor 6, mapped_bus_stop 21, multiple_platform_candidate 6
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- OSRM car baseline: 24.211 km, 2036 sec

## Aluva KSRTC Stand → Kothamangalam Private Bus Stand (`aluva_kothamangalam`)

- Route-scoped OSM caches: none
- Stops: 49; coordinates assigned: 44; unmapped: 5; coordinate quality: approximate_anchor 2, approximate_poi_anchor 6, candidate_match 2, gtfs_map_anchor 3, mapped_bus_station 1, mapped_bus_stop 24, multiple_platform_candidate 6, unresolved 5
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- Review: Kuruppampady progress review pending: one or more of the hospital, junction, or stand locations is unresolved.
- Review: 5 intermediate stop location(s) remain unmapped; their progress and baseline offsets are interpolated between mapped stops.
- OSRM car baseline: 44.283 km, 3636 sec

| Source order | Stop | Resolution | Reason / candidates |
|---:|---|---|---|
| 31 | Onnam Mile | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 34 | Vaidyasala | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 37 | Kuruppampady Hospital | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 41 | Millupady | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 48 | Thangalam | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |

## Kothamangalam Private Bus Stand → Aluva KSRTC Stand (`kothamangalam_aluva`)

- Route-scoped OSM caches: none
- Stops: 44; coordinates assigned: 39; unmapped: 5; coordinate quality: approximate_anchor 2, approximate_poi_anchor 6, candidate_match 2, gtfs_map_anchor 3, mapped_bus_station 1, mapped_bus_stop 20, multiple_platform_candidate 5, unresolved 5
- OSRM geometry: available; complete
- Review: No OSM cache was assigned; selected coordinate inputs are used, and any remaining gaps stay unmapped.
- Review: Kuruppampady progress review pending: one or more of the hospital, junction, or stand locations is unresolved.
- Review: 5 intermediate stop location(s) remain unmapped; their progress and baseline offsets are interpolated between mapped stops.
- OSRM car baseline: 39.673 km, 3202 sec

| Source order | Stop | Resolution | Reason / candidates |
|---:|---|---|---|
| 2 | Thangalam | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 9 | Millupady | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 13 | Kuruppampady Hospital | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 16 | Vaidyasala | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
| 19 | Onnam Mile | coords_missing | No matching OSM stop candidate lies within 60 m of the route geometry. |
