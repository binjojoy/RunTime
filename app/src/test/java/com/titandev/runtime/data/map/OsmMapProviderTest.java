package com.titandev.runtime.data.map;

import com.titandev.runtime.domain.StopType;

import org.junit.Test;

import java.util.Collections;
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
    public void primaryQueryIsLightweightAndDoesNotExpandStopAreaRelations() {
        String query = OsmMapProvider.buildOverpassPrimaryStopQuery(
                "10.04900,76.33933,10.13186,76.63613");

        assertTrue(query.contains("node[\"highway\"=\"bus_stop\"]"));
        assertTrue(query.contains("node[\"public_transport\"=\"platform\"]"));
        assertTrue(query.contains("node[\"public_transport\"=\"stop_position\"]"));
        assertTrue(query.contains("node[\"amenity\"=\"bus_station\"]"));
        assertTrue(query.contains("way[\"highway\"=\"platform\"]"));
        assertFalse(query.contains("public_transport\"=\"stop_area"));
        assertFalse(query.contains(">;"));
        assertTrue(query.endsWith(");out body center;"));
    }

    @Test
    public void enrichmentQueryExpandsOnlyStopAreaMembersWithRelevantRoles() {
        String query = OsmMapProvider.buildOverpassStopAreaEnrichmentQuery(
                "10.04900,76.33933,10.13186,76.63613");

        assertTrue(query.contains("relation[\"public_transport\"=\"stop_area\"]"));
        assertTrue(query.contains("node(r.areas:\"platform\")"));
        assertTrue(query.contains("way(r.areas:\"stop_position\")"));
        assertTrue(query.contains("node(r.areas:\"platform_entry_only\")"));
        assertFalse(query.contains("node(r.areas:\"address\")"));
        assertFalse(query.contains(".areas >;"));
        assertTrue(query.endsWith(");out body center;"));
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
    public void httpErrorDetailsAreSanitizedWithoutLosingStatusOrCause() {
        MapResult<List<OverpassStop>> result = OsmMapProvider.mapOverpassHttpError(
                406, 0, "<html>Not acceptable near 10.12345,76.12345</html>");

        assertEquals(MapResult.Status.HTTP_NOT_ACCEPTABLE, result.status);
        assertEquals(406, result.httpStatusCode);
        assertTrue(result.errorMessage.contains("Not acceptable"));
        assertFalse(result.errorMessage.contains("<html>"));
        assertFalse(result.errorMessage.contains("10.12345"));
        assertTrue(result.diagnosticMessage.contains("Not acceptable"));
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

        MapResult<OsmMapProvider.OverpassResponseData> result =
                OsmMapProvider.parseOverpassResponseData(
                response, "application/json", 200);

        assertTrue(result.isSuccess());
        assertEquals(1, result.data.candidates.size());
        assertTrue(result.data.candidates.get(0).source.contains("relation #10"));
        assertTrue(result.data.candidates.get(0).source.contains("relation #11"));
        assertEquals(2, result.data.stopAreaRelationCount);
        assertEquals(1, result.data.referencedRelationMemberCount);
        assertEquals(1, result.data.returnedRelationMemberCount);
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
        String actualRemark = "runtime error: database unavailable <html>internal detail</html>";
        MapResult<List<OverpassStop>> result = OsmMapProvider.parseOverpassResponseBody(
                "{\"remark\":\"" + actualRemark.replace("\"", "\\\"") + "\",\"elements\":[]}",
                "application/json",
                200);

        assertEquals(MapResult.Status.SERVER_ERROR, result.status);
        assertEquals(200, result.httpStatusCode);
        assertTrue(result.errorMessage.contains("database/server failure"));
        assertTrue(result.errorMessage.contains("database unavailable"));
        assertFalse(result.errorMessage.contains("<html>"));
        assertTrue(OsmMapProvider.isRetryableOverpassFailure(result));
    }

    @Test
    public void overpassRemarkClassifiesTimeoutAndMemoryFailuresWithBoundedExcerpt() {
        String timeout = "Query timed out after 180 seconds: " + repeat("slow ", 80);
        MapResult<List<OverpassStop>> timeoutResult = OsmMapProvider.parseOverpassResponseBody(
                "{\"remark\":\"" + timeout.trim() + "\"}", "application/json", 200);
        assertEquals(MapResult.Status.TIMEOUT, timeoutResult.status);
        assertTrue(timeoutResult.errorMessage.startsWith("Overpass query timed out"));
        assertTrue(timeoutResult.errorMessage.length() < 240);
        assertTrue(timeoutResult.diagnosticMessage.length() > timeoutResult.errorMessage.length());
        assertTrue(OsmMapProvider.isRetryableOverpassFailure(timeoutResult));

        MapResult<List<OverpassStop>> memoryResult = OsmMapProvider.parseOverpassResponseBody(
                "{\"remark\":\"runtime error: out of memory while allocating result\"}",
                "application/json", 200);
        assertEquals(MapResult.Status.SERVER_ERROR, memoryResult.status);
        assertTrue(memoryResult.errorMessage.startsWith("Overpass memory exhaustion"));
        assertFalse(OsmMapProvider.isRetryableOverpassFailure(memoryResult));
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

    @Test
    public void relationEnrichmentFailureKeepsPrimaryCandidatesAndReportsFailure() {
        OverpassStop direct = new OverpassStop(
                "osm_node_1", "Direct stop", 10.0, 76.0,
                StopType.PASSING_STOP, "OSM", "node/1");
        OsmMapProvider.OverpassResponseData primaryData =
                new OsmMapProvider.OverpassResponseData(
                        Collections.singletonList(direct), 12, 0, 0, 0);
        MapResult<OsmMapProvider.OverpassResponseData> primary =
                MapResult.success(primaryData);
        MapResult<OsmMapProvider.OverpassResponseData> enrichment =
                MapResult.error(MapResult.Status.SERVER_ERROR, 200,
                        "Overpass memory exhaustion: out of memory", 0,
                        "Overpass memory exhaustion: out of memory in relation lookup");

        MapResult<OsmMapProvider.StopDiscoveryData> result =
                OsmMapProvider.combineStopDiscovery(primary, enrichment);

        assertTrue(result.isSuccess());
        assertEquals(Collections.singletonList(direct), result.data.candidates);
        assertEquals(12, result.data.primaryRawElementCount);
        assertEquals(1, result.data.parsedPrimaryCandidateCount);
        assertTrue(result.data.relationEnrichmentWarning.contains("memory exhaustion"));
    }

    @Test
    public void relationEnrichmentTimeoutKeepsPrimaryCandidates() {
        OverpassStop direct = new OverpassStop(
                "osm_way_2", "Way platform", 10.01, 76.01,
                StopType.PASSING_STOP, "OSM", "way/2");
        MapResult<OsmMapProvider.OverpassResponseData> primary = MapResult.success(
                new OsmMapProvider.OverpassResponseData(
                        Collections.singletonList(direct), 5, 0, 0, 0));
        MapResult<OsmMapProvider.OverpassResponseData> enrichment =
                MapResult.error(MapResult.Status.TIMEOUT, 200,
                        "Overpass query timed out: execution deadline exceeded (HTTP 200)");

        MapResult<OsmMapProvider.StopDiscoveryData> result =
                OsmMapProvider.combineStopDiscovery(primary, enrichment);

        assertTrue(result.isSuccess());
        assertEquals(1, result.data.candidates.size());
        assertEquals("osm_way_2", result.data.candidates.get(0).stopId);
        assertTrue(result.data.relationEnrichmentWarning.contains("timed out"));
    }

    @Test
    public void primaryRetrievalFailureIsNotConvertedToEmptySuccess() {
        MapResult<OsmMapProvider.OverpassResponseData> primary =
                MapResult.error(MapResult.Status.TIMEOUT, 200, "primary timed out");
        MapResult<OsmMapProvider.OverpassResponseData> enrichment =
                MapResult.success(new OsmMapProvider.OverpassResponseData(
                        Collections.emptyList(), 0, 0, 0, 0));

        MapResult<OsmMapProvider.StopDiscoveryData> result =
                OsmMapProvider.combineStopDiscovery(primary, enrichment);

        assertFalse(result.isSuccess());
        assertEquals(MapResult.Status.TIMEOUT, result.status);
        assertEquals("primary timed out", result.errorMessage);
    }

    private static String repeat(String value, int count) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < count; i++) {
            builder.append(value);
        }
        return builder.toString();
    }
}
