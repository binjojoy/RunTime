# Route coordinate reconciliation

This report reconciles the supplied ChatGPT CSVs and Gemini DOCX against the canonical route source files. A coordinate means a usable map pin was selected, not that a bus-stop pole was surveyed. Quality and alternatives are retained in `route_coordinate_inputs.csv`.

- Directional route-stop entries: 430
- Entries with selected coordinates: 416
- Entries without coordinates: 14
- Distinct mapped source IDs: 138
- Distinct unmapped stop names: 7
- Coordinates are offline seed inputs; routes do not depend on Overpass at runtime.

## Coordinate quality

| Quality | Route entries |
|---|---:|
| `approximate_anchor` | 9 |
| `approximate_locality_anchor` | 2 |
| `approximate_poi_anchor` | 12 |
| `candidate_match` | 8 |
| `gtfs_map_anchor` | 61 |
| `location_conflict` | 3 |
| `mapped_bus_station` | 2 |
| `mapped_bus_stop` | 242 |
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

- Coordinates selected: 42/49
- Still unmapped:
  - Onnam Mile
  - Vaidyasala
  - Kuruppampady Hospital
  - Kuruppampady Junction
  - Millupady
  - Kanalpalam
  - Thangalam

### kothamangalam_aluva

- Coordinates selected: 37/44
- Still unmapped:
  - Thangalam
  - Kanalpalam
  - Millupady
  - Kuruppampady Junction
  - Kuruppampady Hospital
  - Vaidyasala
  - Onnam Mile

## Conflicts and selections

- **North Paravur private bus stand vs Civil Station:** Gemini places the private stand at `10.14528, 76.23223`, about 454 m from the separate Civil Station pin (`10.14899, 76.23049`). Both coordinate submissions agree on the private-stand pin, but the route source says the terminus is at/near Civil Station. The private-stand pin is retained with `location_conflict`; confirm whether the terminal should instead use the Civil Station location. Gemini also repeats the pin with two different OSM way IDs (`7585510642` and `758551064`); both entries give the same coordinates.
- **North Paravur KSRTC stand:** Gemini's OSM node is selected over the ChatGPT Mapcarta point; the pins are about 32 m apart.
- **Civil Station:** Gemini's OSM node is selected over the ChatGPT GTFS map-centre pin; the pins are about 11 m apart.
- **Palakkattuthazham:** Gemini's AM Road / Vengola OSM candidate is selected over the ChatGPT Mapcarta bus-stop pin, about 90 m away. The exact curb remains approximate.
- **Kothamangalam Private Bus Stand:** Gemini's pin is selected over the ChatGPT aerial-photo viewpoint, about 80 m away. It is also close to the user's earlier candidate coordinate; verify the entrance.
- The forward Aluva–Kothamangalam source has three more stops than the ChatGPT route-stop table. `Perumbavoor` was matched to the supplied `Perumbavoor Town` record and `Kuruppampady Bus Stand` to its supplied registry record; `Kuruppampady Hospital` remains unmapped. The canonical source order was retained.

## Still requiring coordinates

- Kanalpalam
- Kuruppampady Hospital
- Kuruppampady Junction
- Millupady
- Onnam Mile
- Thangalam
- Vaidyasala

These missing intermediate locations do not by themselves block saving when both endpoints and the route geometry are available. They remain visible as unmapped in the route preview and timeline; no coordinates are fabricated.

## Gemini rows parsed

- 31 coordinate rows were read from the supplied DOCX table.
- Sources and OSM references are preserved in the coordinate input CSV.
