# Route coordinate reconciliation

This report reconciles the original ChatGPT/Gemini data and the user's later Google Maps/OSM references against the canonical route source files. A coordinate means a usable map pin was selected, not that a bus-stop pole was surveyed. Quality, rejected locality estimates and alternatives are retained in `route_coordinate_inputs.csv`.

- Directional route-stop entries: 430
- Entries with selected coordinates: 420
- Entries without coordinates: 10
- Distinct mapped source IDs: 140
- Distinct unmapped stop names: 5
- Coordinates are offline seed inputs; routes do not depend on Overpass at runtime.

## Coordinate quality

| Quality | Route entries |
|---|---:|
| `approximate_anchor` | 16 |
| `approximate_locality_anchor` | 2 |
| `approximate_poi_anchor` | 14 |
| `candidate_match` | 8 |
| `gtfs_map_anchor` | 61 |
| `mapped_bus_station` | 2 |
| `mapped_bus_stop` | 240 |
| `multiple_platform_candidate` | 77 |

## Route-by-route mapping

### cherai_np_via_ksrtc

- Coordinates selected: 15/15
- Still unmapped: none

### cherai_np_via_municipal

- Coordinates selected: 15/15
- Still unmapped: none

### np_cherai_via_municipal

- Coordinates selected: 15/15
- Still unmapped: none

### cherai_highcourt_via_vypin

- Coordinates selected: 57/57
- Still unmapped: none

### highcourt_cherai_via_vypin

- Coordinates selected: 57/57
- Still unmapped: none

### cherai_highcourt_direct

- Coordinates selected: 54/54
- Still unmapped: none

### highcourt_cherai_direct

- Coordinates selected: 54/54
- Still unmapped: none

### aluva_np_ksrtc

- Coordinates selected: 35/35
- Still unmapped: none

### np_aluva_ksrtc

- Coordinates selected: 35/35
- Still unmapped: none

### aluva_kothamangalam

- Coordinates selected: 44/49
- Still unmapped:
  - Onnam Mile
  - Vaidyasala
  - Kuruppampady Hospital
  - Millupady
  - Thangalam

### kothamangalam_aluva

- Coordinates selected: 39/44
- Still unmapped:
  - Thangalam
  - Millupady
  - Kuruppampady Hospital
  - Vaidyasala
  - Onnam Mile

## Conflicts and selections

- **North Paravur Private Bus Stand:** The user confirmed the terminal is at Mini Civil Station, at `10.14899, 76.23049`. This replaces the earlier pin 454 m away and removes the private-stand/Civil Station conflict. The selected point is a complex/place anchor (about 7 m from regenerated route geometry), not a surveyed boarding curb.
- **Chendamangalam Junction:** The user supplied OSM bus-stop node `9318978746` at `10.1492, 76.23579`; this replaces the previous candidate and is about 6–7 m from regenerated route geometry in the affected routes.
- **Vypin:** The user identified Vypin Private Bus Stand and supplied `9.974, 76.244` as a locality reference. It is stored as an approximate anchor, not a verified curb. The outbound Cherai → High Court route still reports a 973 m route-order/geometry conflict at this stop; the return direction does not show the same conflict. Confirm the curb and route path before relying on live stop detection.
- **Panikkaru Padi and Government School Pady:** Google Maps place IDs and a shared Puthuvype locality reference (`9.9950, 76.2247`) are recorded. That shared approximate point is not selected because it is about 1.26 km from the generated path and cannot distinguish the two stops. Existing GTFS map-centre pins remain unverified and are flagged against the outbound route geometry (493 m and 767 m).
- **Kuruppampady Junction:** The user supplied `10.10959, 76.51906` (OSM way `1061679796`) as a provisional junction anchor. It is marked approximate; the hospital remains a separate unmapped stop.
- **Kanalpalam:** The user supplied the Nellikuzhi Canal place at `10.0745325, 76.5911287` as a provisional POI anchor. It is marked approximate and does not claim an exact bus-stop curb.
- **Unselected approximate references:** The user-provided Thangalam (`10.06019, 76.635083`) and Perumbavoor (`10.1070, 76.4737`) locality references are not selected because they conflict with the current route geometry/order or place distinct stops at the same approximate point. The Millupady pin (`10.1335, 76.3232`) is explicitly off the Aluva–Kothamangalam corridor.
- **North Paravur KSRTC stand:** Gemini's OSM node is selected over the ChatGPT Mapcarta point; the pins are about 32 m apart.
- **Civil Station:** Gemini's OSM node is selected over the ChatGPT GTFS map-centre pin; the pins are about 11 m apart.
- **Palakkattuthazham:** Gemini's AM Road / Vengola OSM candidate is selected over the ChatGPT Mapcarta bus-stop pin, about 90 m away. The exact curb remains approximate.
- **Kothamangalam Private Bus Stand:** Gemini's pin is selected over the ChatGPT aerial-photo viewpoint, about 80 m away. It is also close to the user's earlier candidate coordinate; verify the entrance.
- The forward Aluva–Kothamangalam source has three more stops than the ChatGPT route-stop table. `Perumbavoor` was matched to the supplied `Perumbavoor Town` record and `Kuruppampady Bus Stand` to its supplied registry record; `Kuruppampady Hospital` remains unmapped. The canonical source order was retained.

## Still requiring coordinates

- Kuruppampady Hospital
- Millupady
- Onnam Mile
- Thangalam
- Vaidyasala

These five missing locations appear in both Aluva ↔ Kothamangalam directions (10 entries total). They do not block saving when endpoints and route geometry are available; they remain visible as unmapped in preview/timeline. Exact curb confirmation is also pending for the approximate Kuruppampady Junction and Kanalpalam anchors, and for the conflicting Vypin, Panikkaru Padi and Government School Pady pins.

## Gemini rows parsed

- 31 coordinate rows were read from the supplied DOCX table.
- Sources and OSM references are preserved in the coordinate input CSV.
