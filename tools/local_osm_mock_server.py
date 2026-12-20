#!/usr/bin/env python3
"""Temporary local mock of the OSM services used by RunTime.

This server is for local development/testing only. It contains synthetic
"Runtime Mock" places so the Android app can exercise its Nominatim, OSRM and
Overpass integration without depending on external network services.

Usage:
    python tools/local_osm_mock_server.py --port 8080

Then on the PC:
    adb reverse tcp:8080 tcp:8080
    .\\gradlew.bat assembleDebug -PruntimeLocalOsmBaseUrl=http://127.0.0.1:8080

It is not part of the Android app and is never shipped in the APK.
"""

from __future__ import annotations

import argparse
import json
import math
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit


PLACES = [
    {
        "osm_id": "900001",
        "name": "Runtime Mock Origin Stand",
        "display_name": "Runtime Mock Origin Stand, Mock Test Town",
        "lat": 10.000000,
        "lon": 76.000000,
        "category": "amenity",
        "type": "bus_station",
    },
    {
        "osm_id": "900003",
        "name": "Runtime Mock Mid Junction",
        "display_name": "Runtime Mock Mid Junction, Mock Test Town",
        "lat": 10.010000,
        "lon": 76.010000,
        "category": "highway",
        "type": "bus_stop",
    },
    {
        "osm_id": "900002",
        "name": "Runtime Mock Destination Stand",
        "display_name": "Runtime Mock Destination Stand, Mock Test Town",
        "lat": 10.020000,
        "lon": 76.020000,
        "category": "amenity",
        "type": "bus_station",
    },
]

OVERPASS_STOPS = [
    {
        "type": "node",
        "id": 910001,
        "lat": 10.000000,
        "lon": 76.000000,
        "tags": {
            "name": "Runtime Mock Origin Bus Stand",
            "amenity": "bus_station",
            "highway": "bus_stop",
        },
    },
    {
        "type": "node",
        "id": 910002,
        "lat": 10.010000,
        "lon": 76.010000,
        "tags": {
            "name": "Runtime Mock Mid Junction",
            "highway": "bus_stop",
        },
    },
    {
        "type": "node",
        "id": 910003,
        "lat": 10.020000,
        "lon": 76.020000,
        "tags": {
            "name": "Runtime Mock Destination Bus Stand",
            "amenity": "bus_station",
            "highway": "bus_stop",
        },
    },
]

OVERPASS_STOP_AREA_ELEMENTS = [
    {
        "type": "relation",
        "id": 910100,
        "tags": {"public_transport": "stop_area"},
        "members": [
            {"type": "node", "ref": 910002, "role": "stop"},
            {"type": "node", "ref": 910004, "role": "platform"},
            {"type": "way", "ref": 910005, "role": "platform"},
            {"type": "node", "ref": 910006, "role": "address"},
        ],
    },
    {"type": "node", "id": 910004, "lat": 10.0105, "lon": 76.0105},
    {"type": "way", "id": 910005, "center": {"lat": 10.011, "lon": 76.011}},
    {"type": "node", "id": 910006, "lat": 10.0102, "lon": 76.0102},
]

LOGGER = None
OVERPASS_ENRICHMENT_REMARK = ""
LOG_LOCK = threading.Lock()


def log_line(message: str) -> None:
    line = f"{time.strftime('%H:%M:%S')} {message}"
    with LOG_LOCK:
        print(line, flush=True)
        if LOGGER is not None:
            LOGGER.write(line + "\n")
            LOGGER.flush()


def haversine_m(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    radius_m = 6371000.0
    phi1 = math.radians(lat1)
    phi2 = math.radians(lat2)
    d_phi = math.radians(lat2 - lat1)
    d_lambda = math.radians(lon2 - lon1)
    a = (
        math.sin(d_phi / 2.0) ** 2
        + math.cos(phi1) * math.cos(phi2) * math.sin(d_lambda / 2.0) ** 2
    )
    return 2.0 * radius_m * math.asin(math.sqrt(a))


def encode_polyline(points: list[tuple[float, float]]) -> str:
    output: list[str] = []
    prev_lat = 0
    prev_lon = 0
    for lat, lon in points:
        lat_i = round(lat * 100000.0)
        lon_i = round(lon * 100000.0)
        for value in (lat_i - prev_lat, lon_i - prev_lon):
            v = ~(value << 1) if value < 0 else (value << 1)
            while v >= 0x20:
                output.append(chr((0x20 | (v & 0x1F)) + 63))
                v >>= 5
            output.append(chr(v + 63))
        prev_lat = lat_i
        prev_lon = lon_i
    return "".join(output)


def parse_osrm_coordinates(path: str) -> list[tuple[float, float]]:
    prefix = "/osrm/route/v1/driving/"
    if not path.startswith(prefix):
        return []
    raw = path[len(prefix):]
    points: list[tuple[float, float]] = []
    for pair in raw.split(";"):
        parts = pair.split(",")
        if len(parts) < 2:
            continue
        try:
            lon = float(parts[0])
            lat = float(parts[1])
        except ValueError:
            continue
        points.append((lat, lon))
    return points


class MockOsmHandler(BaseHTTPRequestHandler):
    server_version = "RuntimeLocalMock/1.0"

    def log_message(self, fmt: str, *args) -> None:  # noqa: A003
        # Suppress the default noisy stderr access-log format.
        return

    def send_json(self, status: int, payload: object) -> None:
        body = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self) -> None:  # noqa: N802
        parsed = urlsplit(self.path)
        path = parsed.path
        query = parse_qs(parsed.query)

        if path == "/health":
            self.send_json(200, {"ok": True, "service": "runtime-local-osm-mock"})
            log_line(f"GET {self.path} -> 200")
            return

        if path == "/nominatim/search":
            q = (query.get("q") or [""])[0].strip().lower()
            if "origin" in q:
                results = [PLACES[0]]
            elif "dest" in q:
                results = [PLACES[2]]
            elif "junction" in q or "mid" in q:
                results = [PLACES[1]]
            else:
                results = PLACES
            self.send_json(200, results)
            log_line(f"GET {self.path} -> 200 ({len(results)} place(s), q={q!r})")
            return

        if path == "/nominatim/reverse":
            try:
                lat = float((query.get("lat") or ["0"])[0])
                lon = float((query.get("lon") or ["0"])[0])
            except ValueError:
                self.send_json(400, {"error": "invalid lat/lon"})
                log_line(f"GET {self.path} -> 400")
                return
            place = dict(PLACES[0])
            place["lat"] = lat
            place["lon"] = lon
            place["display_name"] = f"Runtime Mock Nearest Stop, Mock Test Town ({lat:.5f}, {lon:.5f})"
            place["name"] = "Runtime Mock Nearest Stop"
            self.send_json(200, place)
            log_line(f"GET {self.path} -> 200")
            return

        if path.startswith("/osrm/route/v1/driving/"):
            points = parse_osrm_coordinates(path)
            if len(points) < 2:
                self.send_json(400, {"code": "InvalidQuery", "message": "At least two coordinates required"})
                log_line(f"GET {self.path} -> 400 invalid coordinates")
                return
            origin = points[0]
            destination = points[-1]
            midpoint = (
                (origin[0] + destination[0]) / 2.0,
                (origin[1] + destination[1]) / 2.0,
            )
            geometry_points = [origin, midpoint, destination]
            straight_m = haversine_m(origin[0], origin[1], destination[0], destination[1])
            distance_m = max(10.0, straight_m * 1.05)
            duration_sec = max(5.0, distance_m / 8.33)  # ~30 km/h synthetic baseline
            payload = {
                "code": "Ok",
                "routes": [
                    {
                        "geometry": encode_polyline(geometry_points),
                        "distance": round(distance_m, 2),
                        "duration": round(duration_sec, 2),
                    }
                ],
                "waypoints": [
                    {"name": "Runtime Mock Origin", "distance": 5.0},
                    {"name": "Runtime Mock Destination", "distance": 5.0},
                ],
            }
            self.send_json(200, payload)
            log_line(
                f"GET {self.path} -> 200 route distance_m={distance_m:.1f} "
                f"duration_s={duration_sec:.1f}"
            )
            return

        self.send_json(404, {"error": "not found", "path": path})
        log_line(f"GET {self.path} -> 404")

    def do_POST(self) -> None:  # noqa: N802
        parsed = urlsplit(self.path)
        if parsed.path != "/overpass/api/interpreter":
            self.send_json(404, {"error": "not found", "path": parsed.path})
            log_line(f"POST {self.path} -> 404")
            return

        length = int(self.headers.get("Content-Length") or "0")
        raw_body = self.rfile.read(length).decode("utf-8", errors="replace")
        form = parse_qs(raw_body)
        overpass_ql = (form.get("data") or [""])[0]

        is_enrichment = 'relation["public_transport"="stop_area"]' in overpass_ql
        if "around:" in overpass_ql and not is_enrichment:
            elements = OVERPASS_STOPS
            label = "primary nearby"
        elif is_enrichment:
            required_query_parts = (
                'relation["public_transport"="stop_area"]',
                'node(r.areas:"platform")',
                'way(r.areas:"stop_position")',
                ");out body center;",
            )
            if not all(part in overpass_ql for part in required_query_parts):
                self.send_json(400, {"error": "enrichment query is missing member-role selectors"})
                log_line(f"POST {self.path} -> 400 invalid enrichment query construction")
                return
            if OVERPASS_ENRICHMENT_REMARK:
                self.send_json(200, {
                    "remark": OVERPASS_ENRICHMENT_REMARK,
                    "elements": [],
                })
                log_line(
                    f"POST {self.path} -> 200 (enrichment runtime remark, "
                    f"query_length={len(overpass_ql)})"
                )
                return
            elements = OVERPASS_STOP_AREA_ELEMENTS
            label = "stop-area enrichment"
        else:
            required_query_parts = (
                'node["highway"="bus_stop"]',
                'node["public_transport"="platform"]',
                'node["public_transport"="stop_position"]',
                'way["public_transport"="platform"]',
                ");out body center;",
            )
            if not all(part in overpass_ql for part in required_query_parts):
                self.send_json(400, {"error": "primary query is missing tagged stop selectors"})
                log_line(f"POST {self.path} -> 400 invalid corridor query construction")
                return
            elements = OVERPASS_STOPS
            label = "primary stop discovery"

        payload = {
            "version": 0.6,
            "generator": "runtime-local-osm-mock",
            "elements": elements,
        }
        self.send_json(200, payload)
        log_line(
            f"POST {self.path} -> 200 ({label}, {len(elements)} stop(s), "
            f"overpass_q_length={len(overpass_ql)})"
        )


def main() -> None:
    global LOGGER, OVERPASS_ENRICHMENT_REMARK
    parser = argparse.ArgumentParser(description="Local mock OSM server for RunTime")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8080)
    parser.add_argument("--log-file", default="")
    parser.add_argument(
        "--overpass-enrichment-remark",
        default="",
        help="Return this HTTP 200 JSON remark for stop-area enrichment requests.",
    )
    args = parser.parse_args()
    OVERPASS_ENRICHMENT_REMARK = args.overpass_enrichment_remark

    if args.log_file:
        LOGGER = open(args.log_file, "a", encoding="utf-8")

    server = ThreadingHTTPServer((args.host, args.port), MockOsmHandler)
    print(f"RunTime local mock OSM server listening on http://{args.host}:{args.port}", flush=True)
    print("Press Ctrl+C to stop.", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("Stopping server...", flush=True)
    finally:
        server.server_close()
        if LOGGER is not None:
            LOGGER.close()


if __name__ == "__main__":
    main()
