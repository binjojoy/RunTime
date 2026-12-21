import importlib.util
import json
from pathlib import Path
import sys

import pytest


MODULE_PATH = Path(__file__).resolve().parents[1] / "build_route_seed.py"
SPEC = importlib.util.spec_from_file_location("build_route_seed", MODULE_PATH)
seed = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = seed
SPEC.loader.exec_module(seed)


def stop(name, is_main=False, stop_type="PASSING_STOP"):
    return seed.StopSource(name, is_main, stop_type, 1)


def candidate(ref, name, latitude, longitude, **tags):
    return seed.Candidate(
        ref=ref,
        name=name,
        latitude=latitude,
        longitude=longitude,
        tags=tags,
        cache_sources=("fixture.json",),
    )


def route(stops, hints=None):
    return seed.RouteSource(
        route_id="fixture",
        name="Fixture route",
        bus_note="",
        expected_stops=len(stops),
        stops=stops,
        hints=hints or {},
        reverse_of=None,
        source_file=Path("fixture.route.txt"),
    )


def test_supplied_route_sources_parse_reverse_order_and_2b_detour():
    source_dir = Path(__file__).resolve().parents[1] / "route_sources"
    routes = seed.load_route_sources(source_dir)
    seed.validate_special_source_relationships(routes)
    by_id = {item.route_id: item for item in routes}

    assert len(routes) == 11
    assert len(by_id["aluva_kothamangalam"].stops) == 49
    assert len(by_id["kothamangalam_aluva"].stops) == 44
    assert by_id["kothamangalam_aluva"].stops[0].name == "Kothamangalam Private Bus Stand"
    assert by_id["kothamangalam_aluva"].stops[-1].name == "Aluva KSRTC Stand"

    via = [seed.canonical_name(item.name) for item in by_id["cherai_highcourt_via_vypin"].stops]
    direct = [seed.canonical_name(item.name) for item in by_id["cherai_highcourt_direct"].stops]
    excluded = {
        seed.canonical_name("Panikkaru Padi"),
        seed.canonical_name("Government School Pady"),
        seed.canonical_name("Vypin"),
    }
    assert [name for name in via if name not in excluded] == direct


def test_duplicate_stop_name_fails_source_validation(tmp_path):
    source = tmp_path / "duplicate.route.txt"
    source.write_text(
        "route_id: duplicate\nname: Duplicate test\nstops: 2\n\n"
        "[stops]\n1. Same Place\n2. same-place\n",
        encoding="utf-8",
    )

    with pytest.raises(seed.SeedBuildError, match="repeated stop"):
        seed.parse_route_file(source)


@pytest.mark.parametrize(
    ("left", "right"),
    [
        ("Mudikkarai", "Mudikkarayi"),
        ("Kuruppampady", "Kuruppumpady"),
        ("Erumalapady", "Irumalapady"),
        ("Thankalam", "Thangalam"),
        ("Nangelipady", "Nangelipadi"),
        ("High Court", "High Court Junction"),
    ],
)
def test_supported_name_variants_normalize_together(left, right):
    assert seed.canonical_name(left) == seed.canonical_name(right)


def test_same_name_in_separate_places_is_reported_as_ambiguous():
    source = route([stop("Bank Junction")])
    candidates = [
        candidate("node/1", "Bank Junction", 10.0, 76.0, highway="bus_stop"),
        candidate("node/2", "Bank Junction", 10.5, 76.5, highway="bus_stop"),
    ]

    result = seed._resolve_stop(source.stops[0], source, candidates, None, {}, {})

    assert result.status == "ambiguous"
    assert result.latitude is None
    assert result.candidate_refs == ["node/1", "node/2"]


def test_platform_and_stop_position_at_one_place_are_merged():
    source = route([stop("Central Stop")])
    candidates = [
        candidate(
            "node/1", "Central Stop", 10.0, 76.0,
            highway="bus_stop", public_transport="platform",
        ),
        candidate(
            "node/2", "Central Stop", 10.00005, 76.0,
            public_transport="stop_position",
        ),
    ]

    result = seed._resolve_stop(source.stops[0], source, candidates, None, {}, {})

    assert result.status == "resolved"
    assert result.stop_id == "node/2"
    assert set(result.candidate_refs) == {"node/1", "node/2"}


def test_directional_matching_prefers_candidate_on_left_side():
    source = route([stop("Directional Stop")])
    candidates = [
        candidate("node/left", "Directional Stop", 0.0001, 0.005, highway="bus_stop"),
        candidate("node/right", "Directional Stop", -0.0001, 0.005, highway="bus_stop"),
    ]
    points = [(0.0, 0.0), (0.0, 0.01)]
    geometry = seed.RouteGeometry(
        polyline=seed.encode_polyline(points),
        distance_meters=1_000.0,
        duration_seconds=100.0,
        anchors=points,
    )

    result = seed._resolve_stop(source.stops[0], source, candidates, geometry, {}, {})

    assert result.status == "resolved"
    assert result.stop_id == "node/left"


def test_repeated_route_geometry_projection_respects_source_order():
    points = [(0.0, 0.0), (0.0, 1.0), (1.0, 1.0), (0.0, 1.0), (0.0, 2.0)]

    first = seed.project_to_polyline(0.0, 1.0, points)
    later = seed.project_to_polyline(
        0.0, 1.0, points, minimum_along_meters=250_000.0
    )

    assert first is not None
    assert later is not None
    assert later[1] > first[1]


def test_anchor_far_from_neighboring_main_stops_is_excluded_and_reported():
    source = route([
        stop("First", is_main=True, stop_type="MAJOR_HUB"),
        stop("Wrong candidate", is_main=True, stop_type="MAJOR_HUB"),
        stop("Last", is_main=True, stop_type="MAJOR_HUB"),
    ])
    anchors = [
        candidate("node/1", "First", 0.0, 0.0),
        candidate("node/2", "Wrong candidate", 0.05, 0.2),
        candidate("node/3", "Last", 0.0, 0.1),
    ]

    filtered, indices, warnings = seed.filter_anchor_outliers(source, anchors, [0, 1, 2])

    assert [item.ref for item in filtered] == ["node/1", "node/3"]
    assert indices == [0, 2]
    assert "Wrong candidate" in warnings[0]


def test_unconfirmed_hint_keeps_candidate_unresolved_and_reports_refs():
    source = route(
        [stop("Town Private Stand", is_main=True, stop_type="STAND")],
        {
            seed.canonical_name("Town Private Stand"):
                "UNCONFIRMED. Candidate: way/20 and node/21."
        },
    )
    candidates = [
        candidate("way/20", "Municipal Stand", 10.0, 76.0, amenity="bus_station"),
        candidate("node/21", "Municipal Stand", 10.0, 76.0, highway="bus_stop"),
    ]

    result = seed._resolve_stop(source.stops[0], source, candidates, None, {}, {})

    assert result.status == "manual_confirmation_required"
    assert result.latitude is None
    assert result.candidate_refs == ["way/20", "node/21"]


def test_non_stop_way_geometry_nodes_are_not_candidates(tmp_path):
    cache = tmp_path / "overpass.json"
    cache.write_text(
        json.dumps({
            "elements": [
                {"type": "way", "id": 1, "center": {"lat": 10, "lon": 76},
                 "tags": {"name": "Road only"}},
                {"type": "node", "id": 2, "lat": 10, "lon": 76,
                 "tags": {"name": "Unrelated"}},
            ],
        }),
        encoding="utf-8",
    )

    assert seed.load_candidates([cache]) == []


def test_english_name_tag_is_used_when_primary_name_is_not_english(tmp_path):
    cache = tmp_path / "overpass.json"
    cache.write_text(
        json.dumps({
            "elements": [{
                "type": "node",
                "id": 5,
                "lat": 10.0,
                "lon": 76.0,
                "tags": {
                    "highway": "bus_stop",
                    "name": "സെൻട്രൽ സ്റ്റോപ്പ്",
                    "name:en": "Central Stop",
                },
            }],
        }),
        encoding="utf-8",
    )

    candidates = seed.load_candidates([cache])

    assert len(candidates) == 1
    assert candidates[0].name == "Central Stop"
    assert "സെൻട്രൽ സ്റ്റോപ്പ്" in candidates[0].alternate_names
    assert seed.matching_candidates(stop("Central Stop"), route([stop("Central Stop")]), candidates)


def test_osrm_geometry_is_built_in_anchor_order_with_encoded_polyline():
    expected_points = [(10.0, 76.0), (10.01, 76.01)]
    encoded = seed.encode_polyline(expected_points)
    captured_urls = []

    def fake_request(url, timeout):
        captured_urls.append(url)
        return {
            "code": "Ok",
            "routes": [{"geometry": encoded, "distance": 1_234, "duration": 456}],
        }

    anchors = [
        candidate("node/1", "Start", 10.0, 76.0),
        candidate("node/2", "End", 10.01, 76.01),
    ]
    geometry = seed.build_geometry(
        anchors, "https://osrm.test/route/v1/driving", 10, fake_request
    )

    assert geometry is not None
    assert seed.decode_polyline(geometry.polyline) == expected_points
    assert geometry.distance_meters == 1_234
    assert geometry.duration_seconds == 456
    assert "76.0000000,10.0000000;76.0100000,10.0100000" in captured_urls[0]


def test_generated_asset_keeps_missing_stop_coordinates_null(tmp_path):
    source_dir = tmp_path / "sources"
    source_dir.mkdir()
    (source_dir / "simple.route.txt").write_text(
        "route_id: simple\nname: Simple\nstops: 2\n\n"
        "[stops]\n1. Start (stand)\n2. Missing Stop\n",
        encoding="utf-8",
    )
    cache = tmp_path / "cache.json"
    cache.write_text('{"elements":[]}', encoding="utf-8")

    records, _ = seed.build_seed(
        source_dir,
        [cache],
        tmp_path / "saved_routes.json",
        tmp_path / "review.md",
        tmp_path / "osrm",
        "https://osrm.test/route/v1/driving",
        1,
        offline=True,
    )

    missing = records[0]["stops"][1]
    assert missing["resolution"] == "coords_missing"
    assert missing["latitude"] is None
    assert missing["longitude"] is None


def test_coordinate_input_preserves_quality_and_allows_unmapped_rows(tmp_path):
    source = tmp_path / "coordinate_inputs.csv"
    source.write_text(
        "route_id,stop_name,latitude,longitude,use_coordinate,coordinate_status,source,notes,alternatives\n"
        "fixture,Approximate,10.1,76.2,yes,approximate_anchor,Gemini,Verify entrance,\n"
        "fixture,Unknown,,,no,unresolved,ChatGPT,No coordinate found,\n",
        encoding="utf-8",
    )

    coordinates = seed.load_manual_coordinates(source)
    mapped = seed._resolve_stop(
        stop("Approximate"),
        route([stop("Approximate")]),
        [],
        None,
        {},
        coordinates,
    )

    assert mapped.status == "resolved"
    assert mapped.coordinate_status == "approximate_anchor"
    assert mapped.source == "Gemini"
    assert mapped.coordinate_notes == "Verify entrance"
    assert coordinates[("fixture", seed.canonical_name("Unknown"))].use_coordinate is False


def test_partial_stop_progress_is_interpolated_monotonically():
    assert seed.interpolate_missing_values([0.0, None, None, 12.0]) == [
        0.0, 4.0, 8.0, 12.0
    ]


def test_route_with_unmapped_intermediate_stop_keeps_geometry_and_order(tmp_path):
    source = route([
        stop("Start", is_main=True, stop_type="STAND"),
        stop("Unmapped"),
        stop("End", is_main=True, stop_type="STAND"),
    ])
    encoded = seed.encode_polyline([(0.0, 0.0), (0.0, 0.01)])

    def request_get(_url, _timeout):
        return {
            "code": "Ok",
            "routes": [{"geometry": encoded, "distance": 1_111.0, "duration": 100.0}],
        }

    coordinates = {
        ("fixture", seed.canonical_name("Start")): seed.ManualCoordinate(
            0.0, 0.0, True, "mapped_bus_station", "fixture", "", ""
        ),
        ("fixture", seed.canonical_name("End")): seed.ManualCoordinate(
            0.0, 0.01, True, "mapped_bus_station", "fixture", "", ""
        ),
    }

    record, _ = seed.build_route(
        source,
        [],
        tmp_path,
        "https://example.invalid/route/v1/driving",
        5,
        request_get,
        False,
        coordinates,
    )

    assert record["geometryComplete"] is True
    assert record["allStopsMapped"] is False
    assert [item["name"] for item in record["stops"]] == [
        "Start", "Unmapped", "End"
    ]
    assert record["stops"][1]["latitude"] is None
    assert record["stops"][1]["coordinateStatus"] == "unresolved"
    assert record["stops"][1]["stopId"]
    assert record["stops"][1]["distanceFromOriginKm"] == 0.5555
    assert record["stops"][1]["mapBaselineOffsetSec"] == 50


def test_geometry_uses_every_mapped_stop_as_an_ordered_waypoint(tmp_path):
    source = route([
        stop("Start", is_main=True, stop_type="STAND"),
        stop("Middle"),
        stop("End", is_main=True, stop_type="STAND"),
    ])
    encoded = seed.encode_polyline([(0.0, 0.0), (0.0, 0.005), (0.0, 0.01)])
    captured_urls = []

    def request_get(url, _timeout):
        captured_urls.append(url)
        return {
            "code": "Ok",
            "routes": [{"geometry": encoded, "distance": 1_111.0, "duration": 100.0}],
        }

    coordinates = {
        ("fixture", seed.canonical_name("Start")): seed.ManualCoordinate(
            0.0, 0.0, True, "mapped_bus_station", "fixture", "", ""
        ),
        ("fixture", seed.canonical_name("Middle")): seed.ManualCoordinate(
            0.0, 0.005, True, "mapped_bus_stop", "fixture", "", ""
        ),
        ("fixture", seed.canonical_name("End")): seed.ManualCoordinate(
            0.0, 0.01, True, "mapped_bus_station", "fixture", "", ""
        ),
    }

    record, _ = seed.build_route(
        source,
        [],
        tmp_path,
        "https://example.invalid/route/v1/driving",
        5,
        request_get,
        False,
        coordinates,
    )

    assert "0.0000000,0.0000000;0.0050000,0.0000000;0.0100000,0.0000000" in captured_urls[0]
    assert record["stops"][1]["distanceFromOriginKm"] > 0.0
    assert record["stops"][1]["routeGeometryDistanceMeters"] == 0.0


def test_coordinate_far_from_generated_path_is_marked_for_confirmation(tmp_path):
    source = route([
        stop("Start", is_main=True, stop_type="STAND"),
        stop("Middle"),
        stop("End", is_main=True, stop_type="STAND"),
    ])
    encoded = seed.encode_polyline([(0.0, 0.0), (0.0, 0.01)])

    def request_get(_url, _timeout):
        return {
            "code": "Ok",
            "routes": [{"geometry": encoded, "distance": 1_111.0, "duration": 100.0}],
        }

    coordinates = {
        ("fixture", seed.canonical_name("Start")): seed.ManualCoordinate(
            0.0, 0.0, True, "mapped_bus_station", "fixture", "", ""
        ),
        ("fixture", seed.canonical_name("Middle")): seed.ManualCoordinate(
            0.01, 0.005, True, "mapped_bus_stop", "fixture", "", ""
        ),
        ("fixture", seed.canonical_name("End")): seed.ManualCoordinate(
            0.0, 0.01, True, "mapped_bus_station", "fixture", "", ""
        ),
    }

    record, warnings = seed.build_route(
        source,
        [],
        tmp_path,
        "https://example.invalid/route/v1/driving",
        5,
        request_get,
        False,
        coordinates,
    )

    middle = record["stops"][1]
    assert middle["routeGeometryDistanceMeters"] > 120.0
    assert middle["coordinateStatus"] == "route_geometry_conflict"
    assert middle["sourceCoordinateStatus"] == "mapped_bus_stop"
    assert any("Middle" in warning for warning in warnings)


def test_interpolated_baseline_offsets_are_integer_seconds(tmp_path):
    source = route([
        stop("Start", is_main=True, stop_type="STAND"),
        stop("First missing"),
        stop("Second missing"),
        stop("End", is_main=True, stop_type="STAND"),
    ])
    encoded = seed.encode_polyline([(0.0, 0.0), (0.0, 0.01)])

    def request_get(_url, _timeout):
        return {
            "code": "Ok",
            "routes": [{"geometry": encoded, "distance": 1_111.0, "duration": 101.0}],
        }

    coordinates = {
        ("fixture", seed.canonical_name("Start")): seed.ManualCoordinate(
            0.0, 0.0, True, "mapped_bus_station", "fixture", "", ""
        ),
        ("fixture", seed.canonical_name("End")): seed.ManualCoordinate(
            0.0, 0.01, True, "mapped_bus_station", "fixture", "", ""
        ),
    }

    record, _ = seed.build_route(
        source,
        [],
        tmp_path,
        "https://example.invalid/route/v1/driving",
        5,
        request_get,
        False,
        coordinates,
    )

    offsets = [item["mapBaselineOffsetSec"] for item in record["stops"]]
    assert offsets == [0, 34, 67, 101]
    assert all(type(offset) is int for offset in offsets)
