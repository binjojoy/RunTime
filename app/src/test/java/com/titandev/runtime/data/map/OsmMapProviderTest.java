package com.titandev.runtime.data.map;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class OsmMapProviderTest {

    @Test
    public void boundingBoxUsesSouthWestNorthEastOrder() {
        String filter = OsmMapProvider.buildOverpassBoundingBoxFilter(
                10.04900, 76.33933, 10.13186, 76.63613);

        assertEquals("10.04900,76.33933,10.13186,76.63613", filter);
    }

    @Test
    public void aroundFilterKeepsLatitudeLongitudeOrder() {
        String query = OsmMapProvider.buildOverpassStopQuery(
                "around:80,10.10709,76.35601");

        assertTrue(query.contains("around:80,10.10709,76.35601"));
    }

    @Test
    public void stopQueryExpandsStopAreaRelationsWithoutRouteRelations() {
        String query = OsmMapProvider.buildOverpassStopQuery(
                "10.04900,76.33933,10.13186,76.63613");

        assertTrue(query.contains("relation[\"public_transport\"=\"stop_area\"]"));
        assertTrue(query.contains(")->.stops;"));
        assertTrue(query.contains(")->.stopAreas;"));
        assertTrue(query.contains("(.stops;.stopAreas;.stopAreas >;);out body center;"));
        assertFalse(query.contains("relation[\"route\"=\"bus\"]"));
        assertFalse(query.contains("relation[\"route\"=\"route_master\"]"));
    }

    @Test
    public void http406IsDistinctFromMalformedJsonAndPreservesHttpCode() {
        MapResult<List<OverpassStop>> result = OsmMapProvider.mapOverpassHttpError(406, 0);

        assertEquals(MapResult.Status.HTTP_NOT_ACCEPTABLE, result.status);
        assertEquals(406, result.httpStatusCode);
        assertTrue(result.errorMessage.contains("HTTP 406"));
        assertFalse(OsmMapProvider.isRetryableOverpassFailure(result));

        MapResult<List<OverpassStop>> malformed = OsmMapProvider.parseOverpassResponseBody(
                "{not-json", "application/json", 200);
        assertEquals(MapResult.Status.INVALID_RESPONSE, malformed.status);
        assertEquals(200, malformed.httpStatusCode);
    }

    @Test
    public void parserKeepsOriginalStopsAndOnlyAcceptsQualifiedStopAreaMembers() {
        String response = "{"
                + "\"elements\":["
                + "{\"type\":\"node\",\"id\":1,\"lat\":10.0,\"lon\":76.0,"
                + "\"tags\":{\"highway\":\"bus_stop\",\"name\":\"Standalone\"}},"
                + "{\"type\":\"way\",\"id\":2,\"center\":{\"lat\":10.01,\"lon\":76.01},"
                + "\"tags\":{\"public_transport\":\"platform\",\"name\":\"Way platform\"}},"
                + "{\"type\":\"relation\",\"id\":10,\"center\":{\"lat\":10.0,\"lon\":76.0},"
                + "\"tags\":{\"public_transport\":\"stop_area\"},\"members\":["
                + "{\"type\":\"node\",\"ref\":3,\"role\":\"platform\"},"
                + "{\"type\":\"way\",\"ref\":4,\"role\":\"stop_position\"},"
                + "{\"type\":\"node\",\"ref\":5,\"role\":\"address\"},"
                + "{\"type\":\"node\",\"ref\":3,\"role\":\"platform\"}]},"
                + "{\"type\":\"node\",\"id\":3,\"lat\":10.02,\"lon\":76.02},"
                + "{\"type\":\"way\",\"id\":4,\"center\":{\"lat\":10.03,\"lon\":76.03}},"
                + "{\"type\":\"node\",\"id\":5,\"lat\":10.04,\"lon\":76.04},"
                + "{\"type\":\"node\",\"id\":6,\"lat\":10.05,\"lon\":76.05,\"tags\":{\"name\":\"Unrelated\"}},"
                + "{\"type\":\"way\",\"id\":7,\"geometry\":[{\"lat\":10.06,\"lon\":76.06}]}"
                + "]}";

        MapResult<List<OverpassStop>> result = OsmMapProvider.parseOverpassResponseBody(
                response, "application/json", 200);

        assertTrue(result.isSuccess());
        assertEquals(4, result.data.size());
        assertEquals("osm_node_1", result.data.get(0).stopId);
        assertEquals("osm_way_2", result.data.get(1).stopId);
        assertEquals("osm_node_3", result.data.get(2).stopId);
        assertEquals("osm_way_4", result.data.get(3).stopId);
        assertEquals(10.02, result.data.get(2).latitude, 0.00001);
        assertEquals("Unnamed bus stop", result.data.get(2).name);
        assertTrue(result.data.get(2).source.contains("stop_area relation #10"));
        assertFalse(result.data.get(2).source.contains(", stop_area relation #10"));
        assertFalse(result.data.stream().anyMatch(stop ->
                "osm_node_5".equals(stop.stopId)
                        || "osm_node_6".equals(stop.stopId)
                        || "osm_way_7".equals(stop.stopId)
                        || stop.stopId.contains("relation_10")));
    }

    @Test
    public void multipleStopAreasPreserveMemberProvenanceWithoutDuplicatingMember() {
        String response = "{\"elements\":["
                + "{\"type\":\"relation\",\"id\":10,\"tags\":{\"public_transport\":\"stop_area\"},"
                + "\"members\":[{\"type\":\"node\",\"ref\":3,\"role\":\"platform\"}]},"
                + "{\"type\":\"relation\",\"id\":11,\"tags\":{\"public_transport\":\"stop_area\"},"
                + "\"members\":[{\"type\":\"node\",\"ref\":3,\"role\":\"stop\"}]},"
                + "{\"type\":\"node\",\"id\":3,\"lat\":10.0,\"lon\":76.0}]}";

        MapResult<List<OverpassStop>> result = OsmMapProvider.parseOverpassResponseBody(
                response, "application/json", 200);

        assertTrue(result.isSuccess());
        assertEquals(1, result.data.size());
        assertTrue(result.data.get(0).source.contains("relation #10"));
        assertTrue(result.data.get(0).source.contains("relation #11"));
    }

    @Test
    public void namedRelationProvidesHumanReadableNameForUnnamedMember() {
        String response = "{\"elements\":["
                + "{\"type\":\"relation\",\"id\":30,\"tags\":{"
                + "\"public_transport\":\"stop_area\",\"name:ml\":\"മുനിസിപ്പൽ ബസ് സ്റ്റാൻഡ്\"},"
                + "\"members\":[{\"type\":\"node\",\"ref\":31,\"role\":\"platform\"}]},"
                + "{\"type\":\"node\",\"id\":31,\"lat\":10.0,\"lon\":76.0}]}";

        MapResult<List<OverpassStop>> result = OsmMapProvider.parseOverpassResponseBody(
                response, "application/json", 200);

        assertTrue(result.isSuccess());
        assertEquals(1, result.data.size());
        assertEquals("മുനിസിപ്പൽ ബസ് സ്റ്റാൻഡ്", result.data.get(0).name);
    }

    @Test
    public void multilingualNameIsPreferredToGenericIdFallback() {
        String response = "{\"elements\":["
                + "{\"type\":\"node\",\"id\":32,\"lat\":10.0,\"lon\":76.0,"
                + "\"tags\":{\"highway\":\"bus_stop\",\"name:ml\":\"ബസ് സ്റ്റോപ്പ്\"}}]}";

        MapResult<List<OverpassStop>> result = OsmMapProvider.parseOverpassResponseBody(
                response, "application/json", 200);

        assertTrue(result.isSuccess());
        assertEquals("ബസ് സ്റ്റോപ്പ്", result.data.get(0).name);
        assertFalse(result.data.get(0).name.contains("#"));
    }

    @Test
    public void htmlErrorDocumentWithHttp200IsReportedAsServerError() {
        MapResult<List<OverpassStop>> result = OsmMapProvider.parseOverpassResponseBody(
                "<?xml version=\"1.0\"?><html><body>runtime error</body></html>",
                "text/html; charset=utf-8",
                200);

        assertEquals(MapResult.Status.SERVER_ERROR, result.status);
        assertEquals(200, result.httpStatusCode);
        assertNotNull(result.errorMessage);
        assertTrue(result.errorMessage.contains("runtime error"));
        assertFalse(result.errorMessage.contains("<html>"));
    }

    @Test
    public void overpassJsonRemarkIsReportedAsServerError() {
        MapResult<List<OverpassStop>> result = OsmMapProvider.parseOverpassResponseBody(
                "{\"remark\":\"runtime error: database unavailable\",\"elements\":[]}",
                "application/json",
                200);

        assertEquals(MapResult.Status.SERVER_ERROR, result.status);
        assertEquals(200, result.httpStatusCode);
        assertTrue(OsmMapProvider.isRetryableOverpassFailure(result));
    }

    @Test
    public void permanentOverpassParseErrorIsNotRetried() {
        MapResult<List<OverpassStop>> result = OsmMapProvider.parseOverpassResponseBody(
                "{not-json", "application/json", 200);

        assertEquals(MapResult.Status.INVALID_RESPONSE, result.status);
        assertFalse(OsmMapProvider.isRetryableOverpassFailure(result));
    }

    @Test
    public void validEmptyOverpassResponseRemainsSuccessful() {
        MapResult<List<OverpassStop>> result = OsmMapProvider.parseOverpassResponseBody(
                "{\"elements\":[]}",
                "application/json",
                200);

        assertTrue(result.isSuccess());
        assertTrue(result.data.isEmpty());
    }
}
