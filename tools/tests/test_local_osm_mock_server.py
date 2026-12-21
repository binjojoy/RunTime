import importlib.util
import json
import sys
import threading
from http.server import ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlencode
from urllib.request import Request, urlopen

import pytest


MODULE_PATH = Path(__file__).resolve().parents[1] / "local_osm_mock_server.py"
SPEC = importlib.util.spec_from_file_location("local_osm_mock_server", MODULE_PATH)
mock = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = mock
SPEC.loader.exec_module(mock)


@pytest.fixture
def mock_endpoint():
    server = ThreadingHTTPServer(("127.0.0.1", 0), mock.MockOsmHandler)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield f"http://127.0.0.1:{server.server_port}/overpass/api/interpreter"
    finally:
        server.shutdown()
        server.server_close()
        thread.join(timeout=3)


def post_query(endpoint, query):
    request = Request(
        endpoint,
        data=urlencode({"data": query}).encode("utf-8"),
        headers={"Content-Type": "application/x-www-form-urlencoded"},
        method="POST",
    )
    with urlopen(request, timeout=5) as response:
        return response.status, json.loads(response.read().decode("utf-8"))


def test_mock_returns_primary_candidates_without_relation_expansion(mock_endpoint):
    query = (
        '[out:json][timeout:25];(node["highway"="bus_stop"](around:80,10,76);'
        'way["public_transport"="platform"](around:80,10,76););out body center;'
    )

    status, payload = post_query(mock_endpoint, query)

    assert status == 200
    assert len(payload["elements"]) == 3
    assert not any(
        element.get("type") == "relation" for element in payload["elements"]
    )


def test_mock_returns_relation_members_as_a_separate_stage(mock_endpoint):
    query = (
        '[out:json][timeout:25];relation["public_transport"="stop_area"]'
        '(10,76,11,77)->.areas;(.areas;node(r.areas:"platform");'
        'way(r.areas:"stop_position"););out body center;'
    )

    status, payload = post_query(mock_endpoint, query)

    assert status == 200
    assert any(element.get("type") == "relation" for element in payload["elements"])
    assert any(element.get("id") == 910004 for element in payload["elements"])


def test_mock_can_return_http_200_runtime_remark_for_enrichment(
    mock_endpoint, monkeypatch
):
    monkeypatch.setattr(
        mock, "OVERPASS_ENRICHMENT_REMARK", "runtime error: database unavailable"
    )
    query = (
        '[out:json][timeout:25];relation["public_transport"="stop_area"]'
        '(10,76,11,77)->.areas;(.areas;node(r.areas:"platform");'
        'way(r.areas:"stop_position"););out body center;'
    )

    status, payload = post_query(mock_endpoint, query)

    assert status == 200
    assert payload["remark"] == "runtime error: database unavailable"
    assert payload["elements"] == []
