#!/usr/bin/env python3
"""Reconcile supplied coordinate submissions against the canonical route files."""

from __future__ import annotations

import argparse
import csv
import importlib.util
import math
import re
import sys
import xml.etree.ElementTree as ET
import zipfile
from collections import Counter
from dataclasses import dataclass
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
DEFAULT_ROUTE_SOURCE_DIR = ROOT / "tools" / "route_sources"
DEFAULT_COORDINATE_OUTPUT = ROOT / "tools" / "route_coordinate_inputs.csv"
DEFAULT_REPORT_OUTPUT = ROOT / "tools" / "route_coordinate_review.md"
DOCX_NS = {"w": "http://schemas.openxmlformats.org/wordprocessingml/2006/main"}
_SEED_BUILDER = None

CHATGPT_ROUTE_IDS = {
    "cherai_np_via_ksrtc": "cherai_np_ksrtc",
    "cherai_np_via_municipal": "cherai_np_municipal",
    "np_cherai_via_municipal": "np_cherai_municipal",
    "cherai_highcourt_via_vypin": "cherai_highcourt_vypin",
    "highcourt_cherai_via_vypin": "highcourt_cherai_vypin",
    "cherai_highcourt_direct": "cherai_highcourt_direct",
    "highcourt_cherai_direct": "highcourt_cherai_direct",
    "aluva_np_ksrtc": "aluva_northparavur",
    "np_aluva_ksrtc": "northparavur_aluva",
    "aluva_kothamangalam": "aluva_kothamangalam",
    "kothamangalam_aluva": "kothamangalam_aluva",
}

NORTH_PARAVUR_KSRTC_ROUTES = {
    "cherai_np_via_ksrtc",
    "aluva_np_ksrtc",
    "np_aluva_ksrtc",
}
NORTH_PARAVUR_PRIVATE_ROUTES = {
    "cherai_np_via_ksrtc",
    "cherai_np_via_municipal",
    "np_cherai_via_municipal",
}
ALUVA_KOTHAMANGALAM_ROUTES = {
    "aluva_kothamangalam",
    "kothamangalam_aluva",
}
NORTH_PARAVUR_CIVIL_STATION_ROUTES = {
    "aluva_np_ksrtc",
    "np_aluva_ksrtc",
}

CSV_FIELDS = [
    "route_id",
    "sequence_order",
    "stop_name",
    "stop_type",
    "is_main",
    "coordinate_id",
    "latitude",
    "longitude",
    "use_coordinate",
    "coordinate_status",
    "source",
    "notes",
    "alternatives",
]


@dataclass(frozen=True)
class GeminiRecord:
    name: str
    status: str
    latitude: float
    longitude: float
    source: str
    notes: str


@dataclass(frozen=True)
class CoordinateRecord:
    route_id: str
    sequence_order: int
    stop_name: str
    stop_type: str
    is_main: bool
    coordinate_id: str
    latitude: float | None
    longitude: float | None
    coordinate_status: str
    source: str
    notes: str
    alternatives: str

    @property
    def has_coordinates(self) -> bool:
        return self.latitude is not None and self.longitude is not None


def load_seed_builder():
    global _SEED_BUILDER
    if _SEED_BUILDER is not None:
        return _SEED_BUILDER
    module_path = ROOT / "tools" / "build_route_seed.py"
    spec = importlib.util.spec_from_file_location("build_route_seed", module_path)
    if spec is None or spec.loader is None:
        raise ValueError(f"Unable to load route parser at {module_path}")
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    _SEED_BUILDER = module
    return module


def parse_gemini_docx(path: Path) -> dict[str, GeminiRecord]:
    try:
        with zipfile.ZipFile(path) as document:
            xml = ET.fromstring(document.read("word/document.xml"))
    except (OSError, KeyError, ET.ParseError, zipfile.BadZipFile) as error:
        raise ValueError(f"Cannot read Gemini coordinate document {path}: {error}") from error

    records: dict[str, GeminiRecord] = {}
    for row in xml.findall(".//w:tr", DOCX_NS):
        cells = [
            "".join(node.text or "" for node in cell.findall(".//w:t", DOCX_NS)).strip()
            for cell in row.findall("./w:tc", DOCX_NS)
        ]
        if len(cells) < 4 or not cells[0] or cells[0].casefold() == "stop / pair":
            continue
        match = re.search(r"(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)", cells[2])
        if not match:
            continue
        key = normalize_name(cells[0])
        record = GeminiRecord(
            name=cells[0],
            status=cells[1],
            latitude=float(match.group(1)),
            longitude=float(match.group(2)),
            source=cells[3],
            notes=cells[4] if len(cells) > 4 else "",
        )
        previous = records.get(key)
        if previous:
            if (previous.latitude, previous.longitude) != (
                    record.latitude, record.longitude):
                raise ValueError(
                    f"Gemini document has conflicting coordinates for {cells[0]}"
                )
            records[key] = GeminiRecord(
                previous.name,
                previous.status,
                previous.latitude,
                previous.longitude,
                "; ".join(dict.fromkeys((previous.source, record.source))),
                "; ".join(dict.fromkeys((previous.notes, record.notes))),
            )
        else:
            records[key] = record
    return records


def normalize_name(value: str) -> str:
    builder = load_seed_builder()
    return builder.canonical_name(value)


def load_csv_rows(path: Path) -> list[dict[str, str]]:
    try:
        with path.open(newline="", encoding="utf-8-sig") as file:
            return list(csv.DictReader(file))
    except OSError as error:
        raise ValueError(f"Cannot read coordinate input {path}: {error}") from error


def distance_meters(
    first_latitude: float,
    first_longitude: float,
    second_latitude: float,
    second_longitude: float,
) -> float:
    earth_radius_m = 6_371_000.0
    lat1, lat2 = math.radians(first_latitude), math.radians(second_latitude)
    delta_lat = lat2 - lat1
    delta_lon = math.radians(second_longitude - first_longitude)
    haversine = (
        math.sin(delta_lat / 2.0) ** 2
        + math.cos(lat1) * math.cos(lat2) * math.sin(delta_lon / 2.0) ** 2
    )
    return 2.0 * earth_radius_m * math.asin(math.sqrt(haversine))


def _row_for_stop(
    route_id: str,
    stop_name: str,
    route_rows: list[dict[str, str]],
    registry: dict[str, dict[str, str]],
) -> dict[str, str] | None:
    search_names = [stop_name]
    if normalize_name(stop_name) == normalize_name("North Paravur KSRTC Bus Stand"):
        search_names.append("KSRTC Bus Station")
    keys = {normalize_name(name) for name in search_names}
    matches = [
        row for row in route_rows
        if normalize_name(row["stop_name"]) in keys
    ]
    if len(matches) > 1:
        raise ValueError(f"{route_id}: multiple coordinate rows match {stop_name}")
    if matches:
        return matches[0]

    fallback_ids = {
        ("aluva_kothamangalam", normalize_name("Perumbavoor")): "perumbavoor_town",
        ("aluva_kothamangalam", normalize_name("Kuruppampady Bus Stand")):
            "kuruppampady_bus_stand",
        ("aluva_kothamangalam", normalize_name("Kuruppampady Hospital")):
            "kuruppampady_hospital",
    }
    fallback_id = fallback_ids.get((route_id, normalize_name(stop_name)))
    if fallback_id:
        return registry.get(fallback_id)
    return None


def _base_record(
    route_id: str,
    sequence_order: int,
    stop,
    source_row: dict[str, str] | None,
    registry: dict[str, dict[str, str]],
) -> CoordinateRecord:
    registry_row = registry.get(source_row.get("stop_id", "")) if source_row else None
    if source_row is None:
        return CoordinateRecord(
            route_id,
            sequence_order,
            stop.name,
            stop.stop_type,
            stop.is_main,
            "",
            None,
            None,
            "unresolved",
            "No matching coordinate record in the supplied submissions.",
            "No coordinate was guessed.",
            "",
        )

    row_id = source_row.get("stop_id", "")
    details = registry_row or source_row
    raw_lat = source_row.get("latitude", "") or details.get("latitude", "")
    raw_lon = source_row.get("longitude", "") or details.get("longitude", "")
    latitude = float(raw_lat) if raw_lat else None
    longitude = float(raw_lon) if raw_lon else None
    status = source_row.get("coordinate_status", "") or details.get(
        "coordinate_status", "unresolved"
    )
    return CoordinateRecord(
        route_id,
        sequence_order,
        stop.name,
        stop.stop_type,
        stop.is_main,
        row_id,
        latitude,
        longitude,
        status if latitude is not None else "unresolved",
        (
            "ChatGPT coordinate set"
            + (f" ({source_row.get('coordinate_source_url', '')})"
               if source_row.get("coordinate_source_url") else "")
            if "route_id" in source_row
            else "ChatGPT stop-coordinate registry"
        ),
        details.get("coordinate_notes", ""),
        details.get("coordinate_alternatives", ""),
    )


def _apply_gemini_record(
    record: CoordinateRecord,
    gemini: dict[str, GeminiRecord],
) -> CoordinateRecord:
    key = normalize_name(record.stop_name)
    gemini_record = gemini.get(key)
    if gemini_record is None:
        return record

    route_id = record.route_id
    applies = (
        (key == normalize_name("North Paravur Private Bus Stand")
         and route_id in NORTH_PARAVUR_PRIVATE_ROUTES)
        or (key == normalize_name("North Paravur KSRTC Bus Stand")
            and route_id in NORTH_PARAVUR_KSRTC_ROUTES)
        or (key == normalize_name("Civil Station")
            and route_id in NORTH_PARAVUR_CIVIL_STATION_ROUTES)
        or (key == normalize_name("Palakkattuthazham")
            and route_id in ALUVA_KOTHAMANGALAM_ROUTES)
        or (key == normalize_name("Kothamangalam Private Bus Stand")
            and route_id in ALUVA_KOTHAMANGALAM_ROUTES)
    )
    if not applies:
        return record

    alternatives = record.alternatives
    if (record.has_coordinates
            and distance_meters(
                record.latitude,
                record.longitude,
                gemini_record.latitude,
                gemini_record.longitude,
            ) > 1.0):
        alternate = f"{record.latitude:.6f},{record.longitude:.6f} (ChatGPT)"
        alternatives = "; ".join(part for part in (alternatives, alternate) if part)

    status = record.coordinate_status
    notes = record.notes
    if key == normalize_name("North Paravur Private Bus Stand"):
        status = "location_conflict"
        notes = (
            "ChatGPT and Gemini agree on this private-stand pin, but it is "
            "approximately 454 m from the separate Civil Station pin. The route "
            "source says the terminal is at/near Civil Station; confirm the intended "
            "terminal before relying on this endpoint."
        )
    elif key == normalize_name("North Paravur KSRTC Bus Stand"):
        status = "mapped_bus_stop"
        notes = (
            "Gemini identifies the KSRTC stand by OSM node; the ChatGPT stop pin "
            "is about 32 m away and is retained as an alternative."
        )
    elif key == normalize_name("Civil Station"):
        status = "mapped_bus_stop"
        notes = (
            "Gemini OSM node is selected; its pin is about 11 m from the ChatGPT "
            "GTFS map-centre anchor."
        )
    elif key == normalize_name("Palakkattuthazham"):
        status = "candidate_match"
        notes = (
            "Gemini's named AM Road / Vengola candidate is selected. It is about "
            "90 m from the ChatGPT Mapcarta bus-stop pin; verify the exact curb."
        )
    elif key == normalize_name("Kothamangalam Private Bus Stand"):
        status = "approximate_anchor"
        notes = (
            "Gemini's stand candidate is selected. It is about 80 m from the "
            "ChatGPT aerial-photo viewpoint and near the user's earlier candidate "
            "coordinate; verify the entrance."
        )

    notes = "; ".join(
        part for part in (
            f"Gemini status: {gemini_record.status}",
            gemini_record.notes,
            notes,
        ) if part
    )
    return CoordinateRecord(
        record.route_id,
        record.sequence_order,
        record.stop_name,
        record.stop_type,
        record.is_main,
        record.coordinate_id,
        gemini_record.latitude,
        gemini_record.longitude,
        status,
        f"Gemini document ({gemini_record.source})",
        notes or gemini_record.status,
        alternatives,
    )


def reconcile(
    route_source_dir: Path,
    chatgpt_dir: Path,
    gemini_docx: Path,
) -> tuple[list[CoordinateRecord], dict[str, GeminiRecord]]:
    builder = load_seed_builder()
    routes = builder.load_route_sources(route_source_dir)
    chat_routes = load_csv_rows(chatgpt_dir / "runtime_route_stops.csv")
    registry_rows = load_csv_rows(chatgpt_dir / "runtime_stop_coordinates.csv")
    gemini = parse_gemini_docx(gemini_docx)
    registry = {row["stop_id"]: row for row in registry_rows}
    grouped: dict[str, list[dict[str, str]]] = {}
    for row in chat_routes:
        grouped.setdefault(row["route_id"], []).append(row)

    records: list[CoordinateRecord] = []
    for route in routes:
        chat_id = CHATGPT_ROUTE_IDS.get(route.route_id)
        if chat_id is None or chat_id not in grouped:
            raise ValueError(f"No ChatGPT route mapping exists for {route.route_id}")
        route_rows = grouped[chat_id]
        for index, stop in enumerate(route.stops):
            source_row = _row_for_stop(route.route_id, stop.name, route_rows, registry)
            record = _base_record(
                route.route_id, index, stop, source_row, registry
            )
            records.append(_apply_gemini_record(record, gemini))
    return records, gemini


def write_coordinate_csv(path: Path, records: list[CoordinateRecord]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", newline="", encoding="utf-8") as file:
        writer = csv.DictWriter(file, fieldnames=CSV_FIELDS)
        writer.writeheader()
        for record in records:
            writer.writerow({
                "route_id": record.route_id,
                "sequence_order": record.sequence_order,
                "stop_name": record.stop_name,
                "stop_type": record.stop_type,
                "is_main": "true" if record.is_main else "false",
                "coordinate_id": record.coordinate_id,
                "latitude": "" if record.latitude is None else f"{record.latitude:.7f}",
                "longitude": "" if record.longitude is None else f"{record.longitude:.7f}",
                "use_coordinate": "yes" if record.has_coordinates else "no",
                "coordinate_status": record.coordinate_status,
                "source": record.source,
                "notes": record.notes,
                "alternatives": record.alternatives,
            })


def render_report(records: list[CoordinateRecord], gemini: dict[str, GeminiRecord]) -> str:
    by_route: dict[str, list[CoordinateRecord]] = {}
    for record in records:
        by_route.setdefault(record.route_id, []).append(record)
    mapped = [record for record in records if record.has_coordinates]
    unresolved = [record for record in records if not record.has_coordinates]
    unique_ids = {record.coordinate_id for record in mapped if record.coordinate_id}
    unique_unresolved = sorted({record.stop_name for record in unresolved})
    statuses = Counter(record.coordinate_status for record in mapped)

    lines = [
        "# Route coordinate reconciliation",
        "",
        "This report reconciles the supplied ChatGPT CSVs and Gemini DOCX against the "
        "canonical route source files. A coordinate means a usable map pin was selected, "
        "not that a bus-stop pole was surveyed. Quality and alternatives are retained in "
        "`route_coordinate_inputs.csv`.",
        "",
        f"- Directional route-stop entries: {len(records)}",
        f"- Entries with selected coordinates: {len(mapped)}",
        f"- Entries without coordinates: {len(unresolved)}",
        f"- Distinct mapped source IDs: {len(unique_ids)}",
        f"- Distinct unmapped stop names: {len(unique_unresolved)}",
        "- Coordinates are offline seed inputs; routes do not depend on Overpass at runtime.",
        "",
        "## Coordinate quality",
        "",
        "| Quality | Route entries |",
        "|---|---:|",
    ]
    for quality, count in sorted(statuses.items()):
        lines.append(f"| `{quality}` | {count} |")

    lines.extend(["", "## Route-by-route mapping", ""])
    for route_id, route_records in by_route.items():
        route_mapped = [record for record in route_records if record.has_coordinates]
        route_missing = [record for record in route_records if not record.has_coordinates]
        lines.extend([
            f"### {route_id}",
            "",
            f"- Coordinates selected: {len(route_mapped)}/{len(route_records)}",
        ])
        if route_missing:
            lines.append("- Still unmapped:")
            lines.extend(f"  - {record.stop_name}" for record in route_missing)
        else:
            lines.append("- Still unmapped: none")
        lines.append("")

    lines.extend([
        "## Conflicts and selections",
        "",
        "- **North Paravur private bus stand vs Civil Station:** Gemini places the "
        "private stand at `10.14528, 76.23223`, about 454 m from the separate Civil "
        "Station pin (`10.14899, 76.23049`). Both coordinate submissions agree on the "
        "private-stand pin, but the route source says the terminus is at/near Civil "
        "Station. The private-stand pin is retained with `location_conflict`; confirm "
        "whether the terminal should instead use the Civil Station location. Gemini "
        "also repeats the pin with two different OSM way IDs (`7585510642` and "
        "`758551064`); both entries give the same coordinates.",
        "- **North Paravur KSRTC stand:** Gemini's OSM node is selected over the "
        "ChatGPT Mapcarta point; the pins are about 32 m apart.",
        "- **Civil Station:** Gemini's OSM node is selected over the ChatGPT GTFS "
        "map-centre pin; the pins are about 11 m apart.",
        "- **Palakkattuthazham:** Gemini's AM Road / Vengola OSM candidate is selected "
        "over the ChatGPT Mapcarta bus-stop pin, about 90 m away. The exact curb remains "
        "approximate.",
        "- **Kothamangalam Private Bus Stand:** Gemini's pin is selected over the "
        "ChatGPT aerial-photo viewpoint, about 80 m away. It is also close to the user's "
        "earlier candidate coordinate; verify the entrance.",
        "- The forward Aluva–Kothamangalam source has three more stops than the "
        "ChatGPT route-stop table. `Perumbavoor` was matched to the supplied "
        "`Perumbavoor Town` record and `Kuruppampady Bus Stand` to its supplied registry "
        "record; `Kuruppampady Hospital` remains unmapped. The canonical source order "
        "was retained.",
        "",
        "## Still requiring coordinates",
        "",
    ])
    for name in unique_unresolved:
        lines.append(f"- {name}")
    lines.extend([
        "",
        "These missing intermediate locations do not by themselves block saving when "
        "both endpoints and the route geometry are available. They remain visible as "
        "unmapped in the route preview and timeline; no coordinates are fabricated.",
        "",
        "## Gemini rows parsed",
        "",
        f"- {len(gemini)} coordinate rows were read from the supplied DOCX table.",
        "- Sources and OSM references are preserved in the coordinate input CSV.",
        "",
    ])
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--chatgpt-dir", type=Path, required=True)
    parser.add_argument("--gemini-docx", type=Path, required=True)
    parser.add_argument("--route-source-dir", type=Path, default=DEFAULT_ROUTE_SOURCE_DIR)
    parser.add_argument("--output", type=Path, default=DEFAULT_COORDINATE_OUTPUT)
    parser.add_argument("--report", type=Path, default=DEFAULT_REPORT_OUTPUT)
    args = parser.parse_args(argv)
    try:
        records, gemini = reconcile(
            args.route_source_dir,
            args.chatgpt_dir,
            args.gemini_docx,
        )
        write_coordinate_csv(args.output, records)
        report = render_report(records, gemini)
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(report, encoding="utf-8")
    except (OSError, ValueError) as error:
        print(f"Coordinate reconciliation failed: {error}", file=sys.stderr)
        return 2
    print(f"Reconciled {len(records)} route-stop entries; wrote {args.output}")
    print(f"Wrote report to {args.report}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
