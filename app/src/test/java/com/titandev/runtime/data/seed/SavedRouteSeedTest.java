package com.titandev.runtime.data.seed;

import com.titandev.runtime.data.map.FetchedCorridor;
import com.titandev.runtime.domain.StopType;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SavedRouteSeedTest {

    @Test
    public void unresolvedStopsAreListedAndPreventSaving() {
        SavedRouteSeed.Route route = SavedRouteSeed.parse(
                "{\"schemaVersion\":1,\"routes\":[{"
                        + "\"routeId\":\"local\",\"name\":\"Local route\","
                        + "\"geometryComplete\":false,\"stops\":["
                        + "{\"name\":\"Start\",\"stopType\":\"STAND\","
                        + "\"resolution\":\"resolved\"},"
                        + "{\"name\":\"Unknown stop\",\"stopType\":\"PASSING_STOP\","
                        + "\"resolution\":\"coords_missing\"}"
                        + "]}]}").routes.get(0);

        assertFalse(route.isSaveable());
        assertEquals(Arrays.asList("Start", "Unknown stop"), route.getUnresolvedStopNames());
        try {
            route.toFetchedCorridor(null);
            fail("A route with missing coordinates must not be converted for saving.");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("mapped endpoints"));
        }
    }

    @Test
    public void completeSeedCreatesCorridorWithPassingStopCodeRulePreserved() {
        String polyline = "_p~iF~ps|U_ulLnnqC";
        SavedRouteSeed.Route route = SavedRouteSeed.parse(
                "{\"schemaVersion\":1,\"attribution\":\"OSM\", \"routes\":[{"
                        + "\"routeId\":\"local\",\"name\":\"Local route\","
                        + "\"routePolylineEncoded\":\"" + polyline + "\","
                        + "\"geometryComplete\":true,\"totalDistanceKm\":2.0,"
                        + "\"mapBaselineDurationSec\":300,\"stops\":["
                        + "{\"stopId\":\"a\",\"name\":\"Start\",\"latitude\":38.5,"
                        + "\"longitude\":-120.2,\"isMain\":true,\"stopType\":\"STAND\","
                        + "\"source\":\"fixture\",\"resolution\":\"resolved\","
                        + "\"distanceFromOriginKm\":0.0,\"mapBaselineOffsetSec\":0,"
                        + "\"sequenceOrder\":0},"
                        + "{\"stopId\":\"b\",\"name\":\"Passing\",\"latitude\":40.7,"
                        + "\"longitude\":-120.95,\"isMain\":false,"
                        + "\"stopType\":\"PASSING_STOP\",\"source\":\"fixture\","
                        + "\"resolution\":\"resolved\",\"distanceFromOriginKm\":2.0,"
                        + "\"mapBaselineOffsetSec\":300,\"sequenceOrder\":1}"
                        + "]}]}").routes.get(0);

        assertTrue(route.isSaveable());
        FetchedCorridor corridor = route.toFetchedCorridor("OSM");

        assertEquals(2, corridor.orderedStops.size());
        assertEquals(StopType.PASSING_STOP, corridor.orderedStops.get(1).stopType);
        assertEquals(2.0, corridor.totalDistanceKm, 0.0);
        assertNotNull(corridor.polylinePoints);
    }

    @Test
    public void missingIntermediateCoordinateDoesNotBlockRouteSave() {
        String polyline = "_p~iF~ps|U_ulLnnqC";
        SavedRouteSeed.Route route = SavedRouteSeed.parse(
                "{\"schemaVersion\":1,\"routes\":[{"
                        + "\"routeId\":\"local\",\"name\":\"Local route\","
                        + "\"routePolylineEncoded\":\"" + polyline + "\","
                        + "\"geometryComplete\":true,\"totalDistanceKm\":2.0,"
                        + "\"mapBaselineDurationSec\":300,\"stops\":["
                        + "{\"stopId\":\"a\",\"name\":\"Start\",\"latitude\":38.5,"
                        + "\"longitude\":-120.2,\"isMain\":true,\"stopType\":\"STAND\","
                        + "\"source\":\"fixture\",\"resolution\":\"resolved\","
                        + "\"coordinateStatus\":\"mapped_bus_station\","
                        + "\"distanceFromOriginKm\":0.0,\"mapBaselineOffsetSec\":0,"
                        + "\"sequenceOrder\":0},"
                        + "{\"stopId\":\"b\",\"name\":\"Unknown stop\","
                        + "\"isMain\":false,\"stopType\":\"PASSING_STOP\","
                        + "\"source\":\"fixture\",\"resolution\":\"coords_missing\","
                        + "\"coordinateStatus\":\"unresolved\","
                        + "\"distanceFromOriginKm\":1.0,\"mapBaselineOffsetSec\":150,"
                        + "\"sequenceOrder\":1},"
                        + "{\"stopId\":\"c\",\"name\":\"End\",\"latitude\":40.7,"
                        + "\"longitude\":-120.95,\"isMain\":true,\"stopType\":\"STAND\","
                        + "\"source\":\"fixture\",\"resolution\":\"resolved\","
                        + "\"coordinateStatus\":\"mapped_bus_station\","
                        + "\"distanceFromOriginKm\":2.0,\"mapBaselineOffsetSec\":300,"
                        + "\"sequenceOrder\":2}"
                        + "]}]}").routes.get(0);

        assertTrue(route.isSaveable());
        assertEquals(Arrays.asList("Unknown stop"), route.getUnresolvedStopNames());

        FetchedCorridor corridor = route.toFetchedCorridor("OSM");
        assertEquals(3, corridor.orderedStops.size());
        assertFalse(corridor.orderedStops.get(1).hasCoordinates);
        assertEquals("unresolved", corridor.orderedStops.get(1).coordinateStatus);
    }

    @Test
    public void missingEndpointCoordinateStillPreventsRouteSave() {
        String polyline = "_p~iF~ps|U_ulLnnqC";
        SavedRouteSeed.Route route = SavedRouteSeed.parse(
                "{\"schemaVersion\":1,\"routes\":[{"
                        + "\"routeId\":\"local\",\"name\":\"Local route\","
                        + "\"routePolylineEncoded\":\"" + polyline + "\","
                        + "\"geometryComplete\":true,\"totalDistanceKm\":2.0,"
                        + "\"mapBaselineDurationSec\":300,\"stops\":["
                        + "{\"stopId\":\"a\",\"name\":\"Start\",\"stopType\":\"STAND\","
                        + "\"resolution\":\"coords_missing\",\"sequenceOrder\":0},"
                        + "{\"stopId\":\"b\",\"name\":\"End\",\"latitude\":40.7,"
                        + "\"longitude\":-120.95,\"stopType\":\"STAND\","
                        + "\"resolution\":\"resolved\",\"distanceFromOriginKm\":2.0,"
                        + "\"mapBaselineOffsetSec\":300,\"sequenceOrder\":1}"
                        + "]}]}").routes.get(0);

        assertFalse(route.isSaveable());
    }

    @Test
    public void editableCorridorKeepsUnresolvedEndpointsExplicitlyUnmapped() {
        String polyline = "_p~iF~ps|U_ulLnnqC";
        SavedRouteSeed.Route route = SavedRouteSeed.parse(
                "{\"schemaVersion\":1,\"routes\":[{" 
                        + "\"routeId\":\"local\",\"name\":\"Local route\"," 
                        + "\"routePolylineEncoded\":\"" + polyline + "\"," 
                        + "\"geometryComplete\":true,\"totalDistanceKm\":2.0," 
                        + "\"mapBaselineDurationSec\":300,\"stops\":[" 
                        + "{\"stopId\":\"a\",\"name\":\"Start\",\"stopType\":\"STAND\"," 
                        + "\"resolution\":\"coords_missing\",\"coordinateStatus\":\"unresolved\"," 
                        + "\"distanceFromOriginKm\":0.0,\"mapBaselineOffsetSec\":0," 
                        + "\"sequenceOrder\":0}," 
                        + "{\"stopId\":\"b\",\"name\":\"End\",\"latitude\":40.7," 
                        + "\"longitude\":-120.95,\"stopType\":\"STAND\"," 
                        + "\"resolution\":\"resolved\",\"coordinateStatus\":\"mapped_bus_station\"," 
                        + "\"distanceFromOriginKm\":2.0,\"mapBaselineOffsetSec\":300," 
                        + "\"sequenceOrder\":1}" 
                        + "]}]}").routes.get(0);

        assertFalse(route.isSaveable());
        FetchedCorridor corridor = route.toEditableCorridor("OSM");

        assertEquals(2, corridor.orderedStops.size());
        assertFalse(corridor.orderedStops.get(0).hasCoordinates);
        assertEquals("unresolved", corridor.orderedStops.get(0).coordinateStatus);
        assertEquals(0.0, corridor.orderedStops.get(0).latitude, 0.0);
        assertEquals(0.0, corridor.orderedStops.get(0).longitude, 0.0);
        assertTrue(corridor.orderedStops.get(1).hasCoordinates);
        assertEquals("mapped_bus_station", corridor.orderedStops.get(1).coordinateStatus);
    }

    @Test
    public void malformedOrUnsupportedSeedIsRejected() {
        for (String json : Arrays.asList(
                "{",
                "{\"schemaVersion\":2,\"routes\":[]}",
                "{\"schemaVersion\":1,\"routes\":[]}")) {
            try {
                SavedRouteSeed.parse(json);
                fail("Invalid seed data should not be accepted.");
            } catch (IllegalArgumentException expected) {
                assertNotNull(expected.getMessage());
            }
        }
    }
}
