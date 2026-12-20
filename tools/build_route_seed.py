#!/usr/bin/env python3
"""Build local saved-route seed data from route text and cached Overpass JSON.

Overpass is never queried by this tool. OSRM is used only while generating
route geometry and its responses are cached under tools/osrm_cache.
"""

from __future__ import annotations

import argparse
import csv
import json
import math
import re
import sys
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass, field
from pathlib import Path
from typing import Callable, Iterable


ROOT = Path(__file__).resolve().parents[1]
DEFAULT_SOURCE_DIR = ROOT / "tools" / "route_sources"
DEFAULT_OUTPUT = ROOT / "app" / "src" / "main" / "assets" / "saved_routes.json"
DEFAULT_REPORT = ROOT / "tools" / "route_seed_review.md"
DEFAULT_OSRM_CACHE = ROOT / "tools" / "osrm_cache"
DEFAULT_OSRM_URL = "https://router.project-osrm.org/route/v1/driving"
OSRM_MAX_WAYPOINTS = 90
MATCH_RADIUS_METERS = 60.0
DEDUP_RADIUS_METERS = 35.0
ANCHOR_MERGE_RADIUS_METERS = 120.0
EARTH_RADIUS_METERS = 6_371_000.0

NAME_VARIANTS = (
    ("mudikkarai", "mudikkarayi"),
    ("kuruppampady", "kuruppampady", "kuruppumpady"),
    ("erumalapady", "irumalapady", "irumalapadi"),
    ("thankalam", "thangalam"),
    ("nangelipady", "nangelipadi"),
    ("high court", "high court junction"),
    ("mes", "m e s"),
    ("aluva ksrtc stand", "aluva ksrtc"),
)

STOP_TAGS = {
    ("highway", "bus_stop"),
    ("highway", "platform"),
    ("public_transport", "platform"),
    ("public_transport", "stop_position"),
    ("amenity", "bus_station"),
}


class SeedBuildError(ValueError):
    pass


@dataclass(frozen=True)
class StopSource:
    name: str
    is_main: bool
    stop_type: str
    line_number: int


@dataclass
class RouteSource:
    route_id: str
    name: str
    bus_note: str
    expected_stops: int | None
    stops: list[StopSource]
    hints: dict[str, str]
    reverse_of: str | None
    source_file: Path


@dataclass(frozen=True)
class Candidate:
    ref: str
    name: str
    latitude: float
    longitude: float
    tags: dict[str, str]
    cache_sources: tuple[str, ...]
    alternate_names: tuple[str, ...] = ()


@dataclass
class Resolution:
    stop_id: str | None
    latitude: float | None
    longitude: float | None
    source: str
    status: str
    reason: str | None
    candidate_refs: list[str] = field(default_factory=list)
    distance_from_origin_km: float | None = None
    map_baseline_offset_sec: int | None = None
    progress_km: float | None = None
    coordinate_status: str | None = None
    coordinate_notes: str | None = None
    coordinate_alternatives: str | None = None
    route_geometry_distance_meters: float | None = None


@dataclass(frozen=True)
class ManualCoordinate:
    latitude: float | None
    longitude: float | None
    use_coordinate: bool
    coordinate_status: str
    source: str
    notes: str
    alternatives: str


@dataclass
class RouteGeometry:
    polyline: str
    distance_meters: float
    duration_seconds: float
    anchors: list[tuple[float, float]]


def normalize_name(value: str) -> str:
    normalized = unicodedata.normalize("NFKC", value).casefold()
    return "".join(char for char in normalized if char.isalnum())


def canonical_name(value: str) -> str:
    key = normalize_name(value)
    for group in NAME_VARIANTS:
        normalized_group = {normalize_name(item) for item in group}
        if key in normalized_group:
            return min(normalized_group)
    return key


def parse_route_file(path: Path) -> RouteSource:
    headers: dict[str, str] = {}
    hints: dict[str, str] = {}
    stops: list[StopSource] = []
    section = ""
    for line_number, raw_line in enumerate(path.read_text(encoding="utf-8-sig").splitlines(), 1):
        line = raw_line.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("[") and line.endswith("]"):
            section = line[1:-1].strip().lower()
            continue
        if section == "stops":
            match = re.fullmatch(r"\d+\.\s+(.+?)(?:\s+\((main|stand)\))?", line, re.IGNORECASE)
            if not match:
                raise SeedBuildError(f"{path.name}:{line_number}: invalid stop line: {line}")
            name = match.group(1).strip()
            marker = (match.group(2) or "").lower()
            stop_type = "STAND" if marker == "stand" else (
                "MAJOR_HUB" if marker == "main" else "PASSING_STOP"
            )
            stops.append(StopSource(name, bool(marker), stop_type, line_number))
        elif section == "hints":
            if "=>" not in line:
                raise SeedBuildError(f"{path.name}:{line_number}: hint needs '=>'")
            key, value = line.split("=>", 1)
            hints[canonical_name(key.strip())] = value.strip()
        elif ":" in line:
            key, value = line.split(":", 1)
            headers[key.strip().lower()] = value.strip()
        else:
            raise SeedBuildError(f"{path.name}:{line_number}: unrecognized line: {line}")

    route_id = headers.get("route_id", "")
    name = headers.get("name", "")
    if not route_id or not name:
        raise SeedBuildError(f"{path.name}: route_id and name are required")
    expected = headers.get("stops")
    expected_count = int(expected) if expected else None
    if expected_count is not None and len(stops) != expected_count:
        raise SeedBuildError(
            f"{path.name}: declared {expected_count} stops but parsed {len(stops)}"
        )
    if headers.get("reverse_of") and stops:
        raise SeedBuildError(f"{path.name}: reverse_of route must not define a [stops] block")
    if not headers.get("reverse_of") and not stops:
        raise SeedBuildError(f"{path.name}: route has no stops")

    seen: dict[str, int] = {}
    for index, stop in enumerate(stops, 1):
        key = canonical_name(stop.name)
        if key in seen:
            raise SeedBuildError(
                f"{path.name}: repeated stop '{stop.name}' at position {index}; "
                f"first appears at position {seen[key]}"
            )
        seen[key] = index

    return RouteSource(
        route_id=route_id,
        name=name,
        bus_note=headers.get("bus_note", ""),
        expected_stops=expected_count,
        stops=stops,
        hints=hints,
        reverse_of=headers.get("reverse_of"),
        source_file=path,
    )


def load_route_sources(source_dir: Path) -> list[RouteSource]:
    files = sorted(source_dir.glob("*.route.txt"))
    if not files:
        raise SeedBuildError(f"No *.route.txt files found in {source_dir}")
    routes = [parse_route_file(path) for path in files]
    by_id = {route.route_id: route for route in routes}
    if len(by_id) != len(routes):
        raise SeedBuildError("Route source files contain duplicate route_id values")
    for route in routes:
        if route.reverse_of:
            source = by_id.get(route.reverse_of)
            if source is None:
                raise SeedBuildError(
                    f"{route.source_file.name}: reverse_of references unknown route "
                    f"'{route.reverse_of}'"
                )
            if source.reverse_of:
                raise SeedBuildError(
                    f"{route.source_file.name}: reverse_of chains are not supported"
                )
            route.stops = list(reversed(source.stops))
            route.hints = dict(source.hints)
            if route.expected_stops is not None and len(route.stops) != route.expected_stops:
                raise SeedBuildError(
                    f"{route.source_file.name}: reverse route stop count does not match"
                )
    return routes


def load_candidates(cache_files: Iterable[Path]) -> list[Candidate]:
    merged: dict[str, Candidate] = {}
    for path in cache_files:
        try:
            document = json.loads(path.read_text(encoding="utf-8-sig"))
        except (OSError, json.JSONDecodeError) as error:
            raise SeedBuildError(f"Cannot read Overpass JSON cache {path}: {error}") from error
        if not isinstance(document, dict) or not isinstance(document.get("elements"), list):
            raise SeedBuildError(f"{path} does not contain an Overpass elements array")
        for element in document["elements"]:
            if not isinstance(element, dict):
                continue
            tags = element.get("tags")
            if not isinstance(tags, dict):
                continue
            if not any(tags.get(key) == value for key, value in STOP_TAGS):
                continue
            name_keys = [
                key for key in tags
                if key == "name"
                or key.startswith("name:")
                or key in {"official_name", "short_name", "loc_name", "alt_name"}
            ]
            names = tuple(sorted({
                value.strip()
                for key in name_keys
                for value in str(tags.get(key, "")).split(";")
                if value.strip()
            }))
            name = next(
                (str(tags.get(key, "")).strip()
                 for key in ("name:en", "name", "official_name", "short_name", "loc_name", "alt_name", "name:ml")
                 if str(tags.get(key, "")).strip()),
                names[0] if names else "",
            )
            if not name:
                continue
            coords = element_coordinates(element)
            if coords is None:
                continue
            ref = f"{element.get('type')}/{element.get('id')}"
            existing = merged.get(ref)
            sources = set(existing.cache_sources if existing else ())
            sources.add(path.name)
            alternate_names = set(existing.alternate_names if existing else ())
            alternate_names.update(existing_names for existing_names in names if existing_names != name)
            if existing:
                alternate_names.update(
                    existing_names
                    for existing_names in (existing.name, *existing.alternate_names)
                    if existing_names != name
                )
            merged[ref] = Candidate(
                ref=ref,
                name=name,
                latitude=coords[0],
                longitude=coords[1],
                tags={str(k): str(v) for k, v in tags.items()},
                cache_sources=tuple(sorted(sources)),
                alternate_names=tuple(sorted(alternate_names)),
            )
    return list(merged.values())


def element_coordinates(element: dict) -> tuple[float, float] | None:
    if "lat" in element and "lon" in element:
        lat, lon = element["lat"], element["lon"]
    else:
        center = element.get("center")
        if not isinstance(center, dict) or "lat" not in center or "lon" not in center:
            return None
        lat, lon = center["lat"], center["lon"]
    try:
        lat, lon = float(lat), float(lon)
    except (TypeError, ValueError):
        return None
    if not math.isfinite(lat) or not math.isfinite(lon) or not -90 <= lat <= 90 or not -180 <= lon <= 180:
        return None
    return lat, lon


def hint_target(hint: str | None) -> str | None:
    if not hint:
        return None
    if "unconfirmed" in hint.casefold() or "confirm" in hint.casefold():
        return None
    return re.split(r"\s+\(", hint, maxsplit=1)[0].strip() or None


def matching_candidates(stop: StopSource, route: RouteSource, candidates: list[Candidate]) -> list[Candidate]:
    aliases = {canonical_name(stop.name)}
    target = hint_target(route.hints.get(canonical_name(stop.name)))
    if target:
        aliases.add(canonical_name(target))
    for group in NAME_VARIANTS:
        keys = {canonical_name(item) for item in group}
        if aliases.intersection(keys):
            aliases.update(keys)
    return [
        candidate
        for candidate in candidates
        if any(
            canonical_name(name) in aliases
            for name in (candidate.name, *candidate.alternate_names)
        )
    ]


def distance_meters(a: tuple[float, float], b: tuple[float, float]) -> float:
    lat1, lon1 = map(math.radians, a)
    lat2, lon2 = map(math.radians, b)
    dlat = lat2 - lat1
    dlon = lon2 - lon1
    h = math.sin(dlat / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin(dlon / 2) ** 2
    return 2 * EARTH_RADIUS_METERS * math.asin(min(1.0, math.sqrt(h)))


def cluster_candidates(candidates: list[Candidate], radius_meters: float) -> list[list[Candidate]]:
    clusters: list[list[Candidate]] = []
    for candidate in candidates:
        destination = next(
            (
                cluster
                for cluster in clusters
                if any(
                    distance_meters(
                        (candidate.latitude, candidate.longitude),
                        (member.latitude, member.longitude),
                    ) <= radius_meters
                    for member in cluster
                )
            ),
            None,
        )
        if destination is None:
            clusters.append([candidate])
        else:
            destination.append(candidate)
    return clusters


def candidate_priority(candidate: Candidate) -> tuple[int, str]:
    tags = candidate.tags
    if tags.get("public_transport") == "stop_position":
        priority = 0
    elif tags.get("amenity") == "bus_station":
        priority = 1
    elif tags.get("public_transport") == "platform":
        priority = 2
    elif tags.get("highway") == "bus_stop":
        priority = 3
    else:
        priority = 4
    return priority, candidate.ref


def project_to_polyline(
    latitude: float,
    longitude: float,
    polyline: list[tuple[float, float]],
    minimum_along_meters: float = 0.0,
    maximum_along_meters: float = math.inf,
) -> tuple[float, float, float, float] | None:
    if len(polyline) < 2:
        return None
    lengths = [
        distance_meters(polyline[index], polyline[index + 1])
        for index in range(len(polyline) - 1)
    ]
    total = sum(lengths)
    best: tuple[float, float, float, float] | None = None
    travelled = 0.0
    lat_scale = math.pi / 180.0 * EARTH_RADIUS_METERS
    for index, (start, end) in enumerate(zip(polyline, polyline[1:])):
        mid_lat = math.radians((start[0] + end[0]) / 2.0)
        x_scale = lat_scale * math.cos(mid_lat)
        sx, sy = start[1] * x_scale, start[0] * lat_scale
        ex, ey = end[1] * x_scale, end[0] * lat_scale
        px, py = longitude * x_scale, latitude * lat_scale
        dx, dy = ex - sx, ey - sy
        denominator = dx * dx + dy * dy
        fraction = 0.0 if denominator == 0 else max(
            0.0, min(1.0, ((px - sx) * dx + (py - sy) * dy) / denominator)
        )
        projected_x, projected_y = sx + fraction * dx, sy + fraction * dy
        offset = math.hypot(px - projected_x, py - projected_y)
        along = travelled + fraction * lengths[index]
        if along < minimum_along_meters or along > maximum_along_meters:
            travelled += lengths[index]
            continue
        cross = dx * (py - sy) - dy * (px - sx)
        item = (offset, along, cross, total)
        if best is None or offset < best[0]:
            best = item
        travelled += lengths[index]
    return best


def encode_polyline(points: list[tuple[float, float]]) -> str:
    encoded: list[str] = []
    previous_lat = 0
    previous_lon = 0
    for latitude, longitude in points:
        lat = round(latitude * 100_000)
        lon = round(longitude * 100_000)
        for value in (lat - previous_lat, lon - previous_lon):
            value = ~(value << 1) if value < 0 else value << 1
            while value >= 0x20:
                encoded.append(chr((0x20 | (value & 0x1F)) + 63))
                value >>= 5
            encoded.append(chr(value + 63))
        previous_lat, previous_lon = lat, lon
    return "".join(encoded)


def decode_polyline(encoded: str) -> list[tuple[float, float]]:
    points: list[tuple[float, float]] = []
    index = 0
    latitude = longitude = 0
    while index < len(encoded):
        values = []
        for _ in range(2):
            result = shift = 0
            while True:
                if index >= len(encoded):
                    raise SeedBuildError("Truncated encoded route geometry")
                value = ord(encoded[index]) - 63
                index += 1
                result |= (value & 0x1F) << shift
                shift += 5
                if value < 0x20:
                    break
            values.append(~(result >> 1) if result & 1 else result >> 1)
        latitude += values[0]
        longitude += values[1]
        points.append((latitude / 100_000.0, longitude / 100_000.0))
    return points


def _osrm_chunk(
    anchors: list[Candidate],
    base_url: str,
    timeout_seconds: int,
    request_get: Callable[[str, int], dict] | None = None,
) -> tuple[list[tuple[float, float]], float, float]:
    coordinates = ";".join(
        f"{candidate.longitude:.7f},{candidate.latitude:.7f}" for candidate in anchors
    )
    url = f"{base_url.rstrip('/')}/{coordinates}?overview=full&geometries=polyline&steps=false"
    if request_get:
        payload = request_get(url, timeout_seconds)
    else:
        request = urllib.request.Request(url, headers={"User-Agent": "RunTime-RouteSeedBuilder/1.0"})
        with urllib.request.urlopen(request, timeout=timeout_seconds) as response:
            payload = json.loads(response.read().decode("utf-8"))
    if payload.get("code") != "Ok" or not payload.get("routes"):
        raise SeedBuildError(f"OSRM did not return a route: {payload.get('code', 'unknown error')}")
    route = payload["routes"][0]
    geometry = route.get("geometry")
    if not isinstance(geometry, str) or not geometry:
        raise SeedBuildError("OSRM response did not contain encoded route geometry")
    return decode_polyline(geometry), float(route["distance"]), float(route["duration"])


def build_geometry(
    anchors: list[Candidate],
    base_url: str,
    timeout_seconds: int,
    request_get: Callable[[str, int], dict] | None = None,
) -> RouteGeometry | None:
    if len(anchors) < 2:
        return None
    points: list[tuple[float, float]] = []
    total_distance = total_duration = 0.0
    chunk_start = 0
    while chunk_start < len(anchors) - 1:
        chunk_end = min(len(anchors), chunk_start + OSRM_MAX_WAYPOINTS)
        chunk_points, distance, duration = _osrm_chunk(
            anchors[chunk_start:chunk_end], base_url, timeout_seconds, request_get
        )
        if points and chunk_points and distance_meters(points[-1], chunk_points[0]) < 2.0:
            chunk_points = chunk_points[1:]
        points.extend(chunk_points)
        total_distance += distance
        total_duration += duration
        if chunk_end == len(anchors):
            break
        chunk_start = chunk_end - 1
    if len(points) < 2:
        raise SeedBuildError("OSRM returned fewer than two route points")
    return RouteGeometry(encode_polyline(points), total_distance, total_duration, [
        (candidate.latitude, candidate.longitude) for candidate in anchors
    ])


def osrm_cache_key(route: RouteSource, anchors: list[Candidate]) -> str:
    payload = {
        "route_id": route.route_id,
        "stops": [(stop.name, stop.is_main) for stop in route.stops],
        "anchors": [(candidate.ref, candidate.latitude, candidate.longitude) for candidate in anchors],
    }
    return json.dumps(payload, ensure_ascii=False, sort_keys=True, separators=(",", ":"))


def load_or_build_geometry(
    route: RouteSource,
    anchors: list[Candidate],
    cache_dir: Path,
    base_url: str,
    timeout_seconds: int,
    request_get: Callable[[str, int], dict] | None,
    offline: bool,
) -> tuple[RouteGeometry | None, str | None]:
    if len(anchors) < 2:
        return None, "Fewer than two unambiguous route anchors were found."
    cache_dir.mkdir(parents=True, exist_ok=True)
    path = cache_dir / f"{route.route_id}.json"
    key = osrm_cache_key(route, anchors)
    if path.exists():
        try:
            saved = json.loads(path.read_text(encoding="utf-8"))
            if saved.get("cache_key") == key:
                return RouteGeometry(
                    saved["polyline"],
                    float(saved["distanceMeters"]),
                    float(saved["durationSeconds"]),
                    [(float(a[0]), float(a[1])) for a in saved["anchors"]],
                ), None
        except (OSError, json.JSONDecodeError, KeyError, TypeError, ValueError):
            pass
    if offline:
        return None, "No matching cached OSRM geometry; network lookup was disabled."
    try:
        geometry = build_geometry(anchors, base_url, timeout_seconds, request_get)
    except (OSError, urllib.error.URLError, TimeoutError, KeyError, TypeError, ValueError, SeedBuildError) as error:
        return None, f"OSRM route geometry unavailable: {error}"
    saved = {
        "cache_key": key,
        "routeId": route.route_id,
        "anchors": [[candidate.latitude, candidate.longitude] for candidate in anchors],
        "polyline": geometry.polyline,
        "distanceMeters": geometry.distance_meters,
        "durationSeconds": geometry.duration_seconds,
        "cachedAtUnixMillis": round(time.time() * 1000),
        "attribution": "© OpenStreetMap contributors",
    }
    path.write_text(json.dumps(saved, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return geometry, None


def get_candidate_groups(
    stop: StopSource, route: RouteSource, candidates: list[Candidate]
) -> list[list[Candidate]]:
    return cluster_candidates(
        matching_candidates(stop, route, candidates), DEDUP_RADIUS_METERS
    )


def filter_anchor_outliers(
    route: RouteSource,
    anchors: list[Candidate],
    anchor_indices: list[int],
) -> tuple[list[Candidate], list[int], list[str]]:
    if len(anchors) < 3:
        return anchors, anchor_indices, []
    accepted_anchors = [anchors[0]]
    accepted_indices = [anchor_indices[0]]
    warnings: list[str] = []
    for index in range(1, len(anchors) - 1):
        previous = anchors[index - 1]
        current = anchors[index]
        following = anchors[index + 1]
        segment = [
            (previous.latitude, previous.longitude),
            (following.latitude, following.longitude),
        ]
        projection = project_to_polyline(current.latitude, current.longitude, segment)
        segment_length = distance_meters(segment[0], segment[1])
        threshold = max(1_500.0, segment_length * 0.35)
        if projection and projection[0] > threshold:
            stop_name = route.stops[anchor_indices[index]].name
            warnings.append(
                f"Skipped out-of-sequence anchor '{stop_name}' ({current.ref}): "
                f"{projection[0]:.0f} m from the line between its neighboring anchors."
            )
            continue
        accepted_anchors.append(current)
        accepted_indices.append(anchor_indices[index])
    accepted_anchors.append(anchors[-1])
    accepted_indices.append(anchor_indices[-1])
    return accepted_anchors, accepted_indices, warnings


def choose_candidate(
    group: list[Candidate],
    polyline: list[tuple[float, float]] | None,
    minimum_along_meters: float = 0.0,
    maximum_along_meters: float = math.inf,
) -> Candidate:
    if polyline and len(polyline) >= 2:
        projected = []
        for candidate in group:
            point = project_to_polyline(
                candidate.latitude,
                candidate.longitude,
                polyline,
                minimum_along_meters,
                maximum_along_meters,
            )
            if point:
                projected.append((candidate, point))
        left_side = [
            item for item in projected
            if item[1][2] > 0 and item[1][0] <= MATCH_RADIUS_METERS
        ]
        if left_side:
            projected = left_side
        if projected:
            projected.sort(key=lambda item: (item[1][0], candidate_priority(item[0])))
            best_candidate, best_projection = projected[0]
            close = [
                candidate for candidate, projection in projected
                if abs(projection[0] - best_projection[0]) <= 2.0
                and candidate_priority(candidate)[0] == candidate_priority(best_candidate)[0]
            ]
            return sorted(close or [best_candidate], key=candidate_priority)[0]
    return sorted(group, key=candidate_priority)[0]


def _manual_coordinate(
    route_id: str,
    stop_name: str,
    manual_coordinates: dict[tuple[str, str], ManualCoordinate],
) -> ManualCoordinate | None:
    return manual_coordinates.get((route_id, canonical_name(stop_name)))


def load_manual_coordinates(
    path: Path | None,
) -> dict[tuple[str, str], ManualCoordinate]:
    if path is None:
        return {}
    if not path.exists():
        raise SeedBuildError(f"Manual coordinate file does not exist: {path}")
    result: dict[tuple[str, str], ManualCoordinate] = {}
    with path.open(newline="", encoding="utf-8-sig") as file:
        reader = csv.DictReader(file)
        required = {"route_id", "stop_name", "latitude", "longitude"}
        if not reader.fieldnames or not required.issubset(reader.fieldnames):
            raise SeedBuildError(
                "Coordinate input must have route_id,stop_name,latitude,longitude columns"
            )
        for line_number, row in enumerate(reader, 2):
            raw_lat = row.get("latitude", "").strip()
            raw_lon = row.get("longitude", "").strip()
            if bool(raw_lat) != bool(raw_lon):
                raise SeedBuildError(
                    f"{path}:{line_number}: latitude and longitude must both be present or blank"
                )
            lat = lon = None
            if raw_lat:
                try:
                    lat, lon = float(raw_lat), float(raw_lon)
                except ValueError as error:
                    raise SeedBuildError(f"{path}:{line_number}: invalid coordinates") from error
                if (not math.isfinite(lat) or not math.isfinite(lon)
                        or not -90 <= lat <= 90 or not -180 <= lon <= 180):
                    raise SeedBuildError(
                        f"{path}:{line_number}: coordinates are outside valid ranges"
                    )
            selected = row.get("use_coordinate", row.get("confirmed", "")).strip().casefold()
            use_coordinate = selected in {"yes", "true", "1"}
            if use_coordinate and lat is None:
                raise SeedBuildError(
                    f"{path}:{line_number}: selected coordinate has no latitude or longitude"
                )
            key = row["route_id"].strip(), canonical_name(row["stop_name"].strip())
            if key in result:
                raise SeedBuildError(f"{path}:{line_number}: duplicate route coordinate")
            result[key] = ManualCoordinate(
                lat,
                lon,
                use_coordinate,
                row.get("coordinate_status", "").strip() or (
                    "mapped_bus_stop" if lat is not None else "unresolved"
                ),
                row.get("source", "").strip() or "manual_coordinates.csv",
                row.get("notes", "").strip(),
                row.get("alternatives", "").strip(),
            )
    return result


def _resolve_stop(
    stop: StopSource,
    route: RouteSource,
    candidates: list[Candidate],
    geometry: RouteGeometry | None,
    anchor_progress: dict[int, float],
    manual_coordinates: dict[tuple[str, str], ManualCoordinate],
) -> Resolution:
    manual = _manual_coordinate(route.route_id, stop.name, manual_coordinates)
    if (manual and manual.use_coordinate
            and manual.latitude is not None and manual.longitude is not None):
        distance_from_origin = None
        baseline_offset = None
        progress_km = None
        route_distance = None
        notes = manual.notes
        if geometry:
            line = decode_polyline(geometry.polyline)
            stop_index = route.stops.index(stop)
            previous_progress = max(
                (progress for index, progress in anchor_progress.items() if index < stop_index),
                default=0.0,
            ) * 1000.0
            next_progress = min(
                (progress for index, progress in anchor_progress.items() if index > stop_index),
                default=math.inf,
            ) * 1000.0
            projection = project_to_polyline(
                manual.latitude,
                manual.longitude,
                line,
                previous_progress,
                next_progress,
            )
            if projection:
                route_distance = projection[0]
                progress_km = projection[1] / 1000.0
                if geometry.distance_meters > 0.0:
                    distance_from_origin = (
                        projection[1] / projection[3] * geometry.distance_meters / 1000.0
                    )
                    baseline_offset = round(
                        projection[1] / projection[3] * geometry.duration_seconds
                    )
                if route_distance > 120.0:
                    warning = (
                        f"Coordinate is {route_distance:.0f} m from the generated route "
                        "geometry; verify the pin or route."
                    )
                    notes = "; ".join(part for part in (notes, warning) if part)
        return Resolution(
            f"manual_{route.route_id}_{normalize_name(stop.name)}",
            manual.latitude,
            manual.longitude,
            manual.source,
            "resolved",
            notes or None,
            distance_from_origin_km=distance_from_origin,
            map_baseline_offset_sec=baseline_offset,
            progress_km=progress_km,
            coordinate_status=manual.coordinate_status,
            coordinate_notes=notes or None,
            coordinate_alternatives=manual.alternatives or None,
            route_geometry_distance_meters=route_distance,
        )

    hint = route.hints.get(canonical_name(stop.name), "")
    if "unconfirmed" in hint.casefold() or "confirm" in hint.casefold():
        mentioned_refs = set(re.findall(r"\b(?:node|way|relation)/\d+\b", hint))
        options = matching_candidates(stop, route, candidates)
        options.extend(candidate for candidate in candidates if candidate.ref in mentioned_refs)
        return Resolution(
            None, None, None, "route source hint: confirmation required",
            "manual_confirmation_required",
            "Source hint explicitly marks this location unconfirmed.",
            [candidate.ref for candidate in options],
            coordinate_status="unresolved",
        )

    groups = get_candidate_groups(stop, route, candidates)
    if geometry:
        polyline = decode_polyline(geometry.polyline)
        stop_index = route.stops.index(stop)
        previous_progress = max(
            (progress for index, progress in anchor_progress.items() if index < stop_index),
            default=0.0,
        ) * 1000.0
        next_progress = min(
            (progress for index, progress in anchor_progress.items() if index > stop_index),
            default=math.inf,
        ) * 1000.0
        projected_groups: list[tuple[list[Candidate], float]] = []
        for group in groups:
            projections = [
                project_to_polyline(
                    item.latitude,
                    item.longitude,
                    polyline,
                    previous_progress,
                    next_progress,
                )
                for item in group
            ]
            valid = [item for item in projections if item and item[0] <= MATCH_RADIUS_METERS]
            if valid:
                projected_groups.append((group, min(item[1] for item in valid)))
        left_side_groups = []
        for item in projected_groups:
            for candidate in item[0]:
                projection = project_to_polyline(
                    candidate.latitude,
                    candidate.longitude,
                    polyline,
                    previous_progress,
                    next_progress,
                )
                if projection and projection[0] <= MATCH_RADIUS_METERS and projection[2] > 0:
                    left_side_groups.append(item)
                    break
        if left_side_groups:
            projected_groups = left_side_groups

        groups = [group for group, _ in projected_groups]
        if not groups:
            return Resolution(
                None, None, None, "cached Overpass candidates",
                "coords_missing",
                "No matching OSM stop candidate lies within 60 m of the route geometry.",
                [candidate.ref for group in get_candidate_groups(stop, route, candidates) for candidate in group],
                coordinate_status="unresolved",
            )
    if not groups:
        return Resolution(
            None, None, None, "cached Overpass candidates", "coords_missing",
            "No matching named stop candidate was found in the supplied OSM cache.",
            coordinate_status="unresolved",
        )
    if len(groups) > 1:
        return Resolution(
            None, None, None, "cached Overpass candidates", "ambiguous",
            "Multiple distinct stop locations match this name; location was not guessed.",
            [candidate.ref for group in groups for candidate in group],
            coordinate_status="ambiguous",
        )

    group = groups[0]
    if geometry:
        selected = choose_candidate(
            group,
            decode_polyline(geometry.polyline),
            previous_progress,
            next_progress,
        )
    else:
        selected = choose_candidate(group, None)
    projection = (
        project_to_polyline(
            selected.latitude,
            selected.longitude,
            decode_polyline(geometry.polyline),
            previous_progress,
            next_progress,
        )
        if geometry else None
    )
    progress_km = projection[1] / 1000.0 if projection else None
    distance_from_origin = None
    baseline_offset = None
    if geometry and projection and geometry.distance_meters > 0:
        distance_from_origin = (
            projection[1] / projection[3] * geometry.distance_meters / 1000.0
        )
        baseline_offset = round(
            projection[1] / projection[3] * geometry.duration_seconds
        )
    sources = ", ".join(sorted({candidate.ref for candidate in group}))
    source_files = ", ".join(sorted({
        cache_source for candidate in group for cache_source in candidate.cache_sources
    }))
    source = f"OSM {selected.ref}; merged representations: {sources}; cache: {source_files}"
    coordinate_status = (
        "mapped_bus_station"
        if selected.tags.get("amenity") == "bus_station"
        else "mapped_bus_stop"
    )
    return Resolution(
        selected.ref,
        selected.latitude,
        selected.longitude,
        source,
        "resolved",
        None,
        [candidate.ref for candidate in group],
        distance_from_origin,
        baseline_offset,
        progress_km,
        coordinate_status,
        route_geometry_distance_meters=projection[0] if projection else None,
    )


def build_route(
    route: RouteSource,
    candidates: list[Candidate],
    cache_dir: Path,
    osrm_url: str,
    timeout_seconds: int,
    request_get: Callable[[str, int], dict] | None,
    offline: bool,
    manual_coordinates: dict[tuple[str, str], ManualCoordinate],
) -> tuple[dict, list[str]]:
    anchor_indices: list[int] = []
    anchors: list[Candidate] = []
    for index, stop in enumerate(route.stops):
        hint = route.hints.get(canonical_name(stop.name), "")
        manual = _manual_coordinate(route.route_id, stop.name, manual_coordinates)
        if (manual and manual.use_coordinate
                and manual.latitude is not None and manual.longitude is not None):
            anchors.append(Candidate(
                ref=f"manual/{route.route_id}/{normalize_name(stop.name)}",
                name=stop.name,
                latitude=manual.latitude,
                longitude=manual.longitude,
                tags={},
                cache_sources=("manual_coordinates.csv",),
            ))
            anchor_indices.append(index)
            continue
        if "unconfirmed" in hint.casefold() or "confirm" in hint.casefold():
            continue
        groups = cluster_candidates(
            matching_candidates(stop, route, candidates),
            ANCHOR_MERGE_RADIUS_METERS,
        )
        if len(groups) == 1:
            anchors.append(choose_candidate(groups[0], None))
            anchor_indices.append(index)

    anchors, anchor_indices, anchor_warnings = filter_anchor_outliers(
        route, anchors, anchor_indices
    )
    geometry, geometry_warning = load_or_build_geometry(
        route, anchors, cache_dir, osrm_url, timeout_seconds, request_get, offline
    )
    line = decode_polyline(geometry.polyline) if geometry else None
    anchor_progress: dict[int, float] = {}
    if line:
        previous_progress = 0.0
        for index, candidate in zip(anchor_indices, anchors):
            projection = project_to_polyline(
                candidate.latitude,
                candidate.longitude,
                line,
                previous_progress,
            )
            if projection:
                anchor_progress[index] = projection[1] / 1000.0
                previous_progress = projection[1]

    resolutions = [
        _resolve_stop(
            stop, route, candidates, geometry, anchor_progress, manual_coordinates
        )
        for stop in route.stops
    ]
    warnings: list[str] = []
    warnings.extend(anchor_warnings)
    if geometry_warning:
        warnings.append(geometry_warning)
    geometry_conflicts = [
        (stop.name, resolution.route_geometry_distance_meters)
        for stop, resolution in zip(route.stops, resolutions)
        if resolution.route_geometry_distance_meters is not None
        and resolution.route_geometry_distance_meters > 120.0
    ]
    if geometry_conflicts:
        warnings.append(
            "Coordinate pins more than 120 m from the generated path: "
            + ", ".join(
                f"{name} ({distance:.0f} m)" for name, distance in geometry_conflicts
            )
            + ". Review these before relying on live stop detection."
        )
    if geometry:
        for earlier in range(len(anchor_indices) - 1):
            first_index = anchor_indices[earlier]
            second_index = anchor_indices[earlier + 1]
            first_progress = anchor_progress.get(first_index)
            second_progress = anchor_progress.get(second_index)
            if first_progress is not None and second_progress is not None and first_progress > second_progress:
                warnings.append(
                    f"Anchor order conflict: {route.stops[first_index].name} appears after "
                    f"{route.stops[second_index].name} on the returned geometry."
                )

    special_names = {
        canonical_name("Kuruppampady Hospital"),
        canonical_name("Kuruppampady Junction"),
        canonical_name("Kuruppampady Bus Stand"),
    }
    special_positions = [
        index for index, stop in enumerate(route.stops)
        if canonical_name(stop.name) in special_names
    ]
    if special_positions:
        special = [
            (route.stops[index].name, resolutions[index].progress_km)
            for index in special_positions
        ]
        if all(progress is not None for _, progress in special):
            sorted_special = sorted(special, key=lambda item: item[1])
            ordered_names = [name for name, _ in sorted_special]
            source_names = [name for name, _ in special]
            warnings.append(
                "Kuruppampady progress review: "
                + " -> ".join(ordered_names)
                + (" (matches source order)." if ordered_names == source_names
                   else " (differs from source order; review before using).")
            )
        else:
            warnings.append(
                "Kuruppampady progress review pending: one or more of the hospital, "
                "junction, or stand locations is unresolved."
            )

    ordered_stops = list(route.stops)
    ordered_resolutions = list(resolutions)
    if len(special_positions) == 3 and all(
        resolutions[index].status == "resolved"
        and resolutions[index].progress_km is not None
        for index in special_positions
    ):
        sorted_special = sorted(
            special_positions,
            key=lambda index: resolutions[index].progress_km,
        )
        for slot, source_index in zip(sorted(special_positions), sorted_special):
            ordered_stops[slot] = route.stops[source_index]
            ordered_resolutions[slot] = resolutions[source_index]

    endpoints_mapped = bool(
        resolutions
        and resolutions[0].latitude is not None
        and resolutions[0].longitude is not None
        and resolutions[-1].latitude is not None
        and resolutions[-1].longitude is not None
    )
    geometry_complete = bool(geometry and endpoints_mapped)
    all_resolved = all(
        result.status == "resolved"
        and result.latitude is not None
        and result.longitude is not None
        for result in ordered_resolutions
    )
    distances = [result.distance_from_origin_km for result in ordered_resolutions]
    offsets = [result.map_baseline_offset_sec for result in ordered_resolutions]
    if geometry_complete and geometry:
        distances[0] = 0.0
        distances[-1] = geometry.distance_meters / 1000.0
        offsets[0] = 0
        offsets[-1] = round(geometry.duration_seconds)
        distances = interpolate_missing_values(distances)
        offsets = [int(round(value)) for value in interpolate_missing_values(offsets)]
        if not all_resolved:
            missing_count = sum(
                result.latitude is None or result.longitude is None
                for result in ordered_resolutions
            )
            warnings.append(
                f"{missing_count} intermediate stop location(s) remain unmapped; "
                "their progress and baseline offsets are interpolated between mapped stops."
            )

    route_record = {
        "routeId": route.route_id,
        "name": route.name,
        "busNote": route.bus_note,
        "sourceFile": route.source_file.name,
        "reverseOf": route.reverse_of,
        "routePolylineEncoded": geometry.polyline if geometry else None,
        "geometryAvailable": geometry is not None,
        "geometryComplete": geometry_complete,
        "allStopsMapped": all_resolved,
        "anchorPathDistanceKm": round(geometry.distance_meters / 1000.0, 3) if geometry else None,
        "anchorPathDurationSec": round(geometry.duration_seconds) if geometry else None,
        "totalDistanceKm": round(geometry.distance_meters / 1000.0, 3) if geometry_complete else None,
        "mapBaselineDurationSec": round(geometry.duration_seconds) if geometry_complete else None,
        "stops": [],
        "reviewNotes": warnings,
    }
    candidates_by_ref = {candidate.ref: candidate for candidate in candidates}
    for index, (stop, result) in enumerate(zip(ordered_stops, ordered_resolutions)):
        candidate_details = []
        for ref in result.candidate_refs:
            candidate = candidates_by_ref.get(ref)
            if candidate:
                candidate_details.append({
                    "ref": candidate.ref,
                    "name": candidate.name,
                    "alternateNames": list(candidate.alternate_names),
                    "latitude": candidate.latitude,
                    "longitude": candidate.longitude,
                    "cacheSources": list(candidate.cache_sources),
                })
        route_record["stops"].append({
            "stopId": result.stop_id or f"unmapped_{route.route_id}_{index + 1}",
            "name": stop.name,
            "latitude": result.latitude,
            "longitude": result.longitude,
            "isMain": stop.is_main,
            "stopType": stop.stop_type,
            "source": result.source,
            "resolution": result.status,
            "coordinateStatus": (
                "route_geometry_conflict"
                if result.route_geometry_distance_meters is not None
                and result.route_geometry_distance_meters > 120.0
                else result.coordinate_status or (
                    "unresolved" if result.latitude is None or result.longitude is None
                    else "mapped_bus_stop"
                )
            ),
            "sourceCoordinateStatus": result.coordinate_status,
            "coordinateNotes": result.coordinate_notes,
            "coordinateAlternatives": result.coordinate_alternatives,
            "routeGeometryDistanceMeters": result.route_geometry_distance_meters,
            "resolutionReason": result.reason,
            "candidateRefs": result.candidate_refs,
            "candidateDetails": candidate_details,
            "sequenceOrder": index,
            "distanceFromOriginKm": distances[index] if geometry_complete else None,
            "mapBaselineOffsetSec": offsets[index] if geometry_complete else None,
        })
    return route_record, warnings


def interpolate_missing_values(values: list[float | int | None]) -> list[float | int]:
    known = [index for index, value in enumerate(values) if value is not None]
    if not known:
        raise SeedBuildError("Cannot interpolate route progress without mapped stops.")
    result: list[float | int] = list(values)
    first, last = known[0], known[-1]
    for index in range(first):
        result[index] = result[first]
    for left, right in zip(known, known[1:]):
        left_value = result[left]
        right_value = result[right]
        if left_value is None or right_value is None:
            raise SeedBuildError("Known route progress value unexpectedly disappeared.")
        for index in range(left + 1, right):
            fraction = (index - left) / (right - left)
            result[index] = left_value + (right_value - left_value) * fraction
    for index in range(last + 1, len(result)):
        result[index] = result[last]
    return result


def validate_special_source_relationships(routes: list[RouteSource]) -> None:
    by_id = {route.route_id: route for route in routes}
    forward = by_id.get("cherai_highcourt_via_vypin")
    direct = by_id.get("cherai_highcourt_direct")
    if forward and direct:
        removed = {
            canonical_name("Panikkaru Padi"),
            canonical_name("Government School Pady"),
            canonical_name("Vypin"),
        }
        expected = [stop.name for stop in forward.stops if canonical_name(stop.name) not in removed]
        actual = [stop.name for stop in direct.stops]
        if [canonical_name(name) for name in expected] != [canonical_name(name) for name in actual]:
            raise SeedBuildError(
                "cherai_highcourt_direct must equal the via-Vypin route minus the three "
                "specified detour stops, without reordering other stops"
            )


def render_review(
    routes: list[dict],
    cache_files: list[Path],
    candidate_count: int,
    raw_element_count: int,
) -> str:
    cache_names = sorted({path.name for path in cache_files})
    all_stops = [stop for route in routes for stop in route["stops"]]
    mapped_total = sum(
        stop["latitude"] is not None and stop["longitude"] is not None
        for stop in all_stops
    )
    geometry_conflict_total = sum(
        stop["coordinateStatus"] == "route_geometry_conflict"
        for stop in all_stops
    )
    lines = [
        "# Saved route seed review",
        "",
        "Generated from the supplied route text and cached OSM data. No route or stop",
        "coordinates were invented. Unmapped stops remain in order without fabricated pins;",
        "corridors can be saved when both endpoints and route geometry are available.",
        "",
        f"- Cached OSM files: {', '.join(cache_names) or 'none'}",
        f"- Raw OSM elements: {raw_element_count}",
        f"- Named stop candidates loaded: {candidate_count}",
        f"- Directional routes: {len(routes)}",
        f"- Saveable routes: {sum(route['geometryComplete'] for route in routes)}",
        f"- Directional route-stop entries: {len(all_stops)}; coordinates assigned: "
        f"{mapped_total}; unmapped: {len(all_stops) - mapped_total}; "
        f"route-geometry conflicts (>120 m): {geometry_conflict_total}",
        "- OSM attribution: © OpenStreetMap contributors (ODbL)",
        "",
    ]
    for route in routes:
        stops = route["stops"]
        counts: dict[str, int] = {}
        for stop in stops:
            quality = stop["coordinateStatus"]
            counts[quality] = counts.get(quality, 0) + 1
        mapped_count = sum(
            stop["latitude"] is not None and stop["longitude"] is not None
            for stop in stops
        )
        unresolved = [
            stop for stop in stops
            if stop["latitude"] is None or stop["longitude"] is None
        ]
        lines.extend([
            f"## {route['name']} (`{route['routeId']}`)",
            "",
            f"- Route-scoped OSM caches: {', '.join(route['cacheFiles']) or 'none'}",
            f"- Stops: {len(stops)}; coordinates assigned: {mapped_count}; "
            f"unmapped: {len(unresolved)}; coordinate quality: "
            + ", ".join(f"{key} {value}" for key, value in sorted(counts.items())),
            f"- OSRM geometry: {'available' if route['geometryAvailable'] else 'unavailable'}; "
            f"{'complete' if route['geometryComplete'] else 'not complete'}",
        ])
        for note in route["reviewNotes"]:
            lines.append(f"- Review: {note}")
        if route["totalDistanceKm"] is not None:
            lines.append(
                f"- OSRM car baseline: {route['totalDistanceKm']:.3f} km, "
                f"{route['mapBaselineDurationSec']} sec"
            )
        elif route["geometryAvailable"]:
            lines.append(
                f"- OSRM anchor path (not a complete route baseline): "
                f"{route['anchorPathDistanceKm']:.3f} km, "
                f"{route['anchorPathDurationSec']} sec"
            )
        if unresolved:
            lines.extend(["", "| Source order | Stop | Resolution | Reason / candidates |", "|---:|---|---|---|"])
            for stop in unresolved:
                reason = stop["resolutionReason"] or ""
                if stop["candidateDetails"]:
                    reason += " Candidates: " + "; ".join(
                        f"{candidate['name']} ({candidate['ref']}, "
                        f"{candidate['latitude']:.6f},{candidate['longitude']:.6f})"
                        for candidate in stop["candidateDetails"]
                    )
                elif stop["candidateRefs"]:
                    reason += " Candidate refs: " + ", ".join(stop["candidateRefs"])
                lines.append(
                    f"| {stop['sequenceOrder'] + 1} | {stop['name']} | "
                    f"{stop['resolution']} | {reason} |"
                )
        lines.append("")
    return "\n".join(lines).rstrip() + "\n"


def count_raw_elements(cache_files: list[Path]) -> int:
    count = 0
    seen_paths: set[str] = set()
    for path in cache_files:
        key = str(path.resolve())
        if key in seen_paths:
            continue
        seen_paths.add(key)
        document = json.loads(path.read_text(encoding="utf-8-sig"))
        count += len(document["elements"])
    return count


def build_seed(
    source_dir: Path,
    cache_files: list[Path],
    output_path: Path,
    report_path: Path,
    osrm_cache: Path,
    osrm_url: str,
    timeout_seconds: int,
    offline: bool = False,
    manual_coordinates_path: Path | None = None,
    request_get: Callable[[str, int], dict] | None = None,
    cache_scopes: dict[str, set[str]] | None = None,
) -> tuple[list[dict], str]:
    routes = load_route_sources(source_dir)
    validate_special_source_relationships(routes)
    all_candidates = load_candidates(cache_files)
    manual_coordinates = load_manual_coordinates(manual_coordinates_path)
    records: list[dict] = []
    for route in routes:
        applicable_caches = [
            path for path in cache_files
            if cache_scopes is None
            or str(path.resolve()) not in cache_scopes
            or route.route_id in cache_scopes[str(path.resolve())]
        ]
        candidates = load_candidates(applicable_caches)
        record, _ = build_route(
            route,
            candidates,
            osrm_cache,
            osrm_url,
            timeout_seconds,
            request_get,
            offline,
            manual_coordinates,
        )
        record["cacheFiles"] = sorted({path.name for path in applicable_caches})
        if not applicable_caches:
            record["reviewNotes"].insert(
                0,
                "No OSM cache was assigned; selected coordinate inputs are used, and any "
                "remaining gaps stay unmapped.",
            )
        records.append(record)
    document = {
        "schemaVersion": 1,
        "attribution": "© OpenStreetMap contributors",
        "routes": records,
    }
    report = render_review(
        records, cache_files, len(all_candidates), count_raw_elements(cache_files)
    )
    output_path.parent.mkdir(parents=True, exist_ok=True)
    report_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(json.dumps(document, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    report_path.write_text(report, encoding="utf-8")
    return records, report


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-dir", type=Path, default=DEFAULT_SOURCE_DIR)
    parser.add_argument(
        "--overpass-cache",
        action="append",
        default=[],
        metavar="ROUTE_ID=PATH",
        help="Bind a cached response to one route (repeat for reverse routes); "
             "use *=PATH only for a cache intentionally valid for every route.",
    )
    parser.add_argument("--manual-coordinates", type=Path)
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--report", type=Path, default=DEFAULT_REPORT)
    parser.add_argument("--osrm-cache", type=Path, default=DEFAULT_OSRM_CACHE)
    parser.add_argument("--osrm-url", default=DEFAULT_OSRM_URL)
    parser.add_argument("--timeout", type=int, default=25)
    parser.add_argument("--offline", action="store_true",
                        help="Do not request uncached OSRM geometry.")
    args = parser.parse_args(argv)
    cache_files: list[Path] = []
    cache_scopes: dict[str, set[str]] = {}
    for spec in args.overpass_cache:
        if "=" not in spec:
            parser.error("--overpass-cache must be ROUTE_ID=PATH")
        route_id, raw_path = spec.split("=", 1)
        path = Path(raw_path)
        cache_files.append(path)
        resolved = str(path.resolve())
        cache_scopes.setdefault(resolved, set()).add(route_id)
    try:
        records, _ = build_seed(
            args.source_dir,
            cache_files,
            args.output,
            args.report,
            args.osrm_cache,
            args.osrm_url,
            args.timeout,
            args.offline,
            args.manual_coordinates,
            cache_scopes=cache_scopes,
        )
    except (OSError, SeedBuildError) as error:
        print(f"Route seed build failed: {error}", file=sys.stderr)
        return 2
    print(f"Wrote {len(records)} routes to {args.output}")
    print(f"Wrote review report to {args.report}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
