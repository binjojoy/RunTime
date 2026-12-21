# Route source files

One file per directional route. Parse these files; do not retype stops. Never invent, add, remove, reorder or 'correct' a stop or its spelling.

## Format
- Lines starting with `#` are comments (read them: they record edits and caveats).
- Header lines are `key: value`: `route_id`, `name`, `bus_note`, `stops` (expected stop count; fail if it does not match), and optionally `reverse_of`.
- `reverse_of: <route_id>`: the route is the referenced route with its stop order reversed. These files have no [stops] block.
- `[stops]` block: one stop per line as `N. Stop name`, optionally ending in `(main)` or `(stand)`. The number is for human checking only; use line order. `(stand)` means a bus stand and counts as a main stop. Stops with no tag are passing stops.
- `[hints]` block: lines of `Stop name => hint`. Hints help matching; they are not coordinates and are not verified unless they say so.
- A place must not appear twice in one route: fail with a clear error.
- The bus service class is not stored here. It is chosen when a bus is added in the app.

## Building the offline seed

Run `python tools\build_route_seed.py` from the repository root. Supply each cached
Overpass response with an explicit route binding; a regional response must not be
used to resolve similarly named places in unrelated corridors. For example:

```powershell
python tools\build_route_seed.py `
  --overpass-cache "aluva_kothamangalam=tools\route_sources\aluva_kothamangalam_overpass.json" `
  --overpass-cache "kothamangalam_aluva=tools\route_sources\aluva_kothamangalam_overpass.json"
```

The builder never calls Overpass. It requests OSRM geometry only for unambiguous
main-stop anchors and caches each response in `tools\osrm_cache`. Use `--offline`
to skip uncached OSRM requests. It writes the app asset
`app\src\main\assets\saved_routes.json` and the review report
`tools\route_seed_review.md`. A route can be saved when its geometry and both
endpoints are valid even if intermediate stops remain unresolved. Those stops stay
in route order and are marked unmapped; coordinate-based stop detection for them
is unavailable until coordinates are supplied. Hints alone are not coordinates:
only reviewed coordinate selections are emitted, with approximate or unresolved
quality retained in the asset and review report.

The cached response `aluva_kothamangalam_overpass.json` is provided for local
seed generation and is attributed to © OpenStreetMap contributors under the ODbL.
Run `python -m pytest tools\tests` to test the builder.
