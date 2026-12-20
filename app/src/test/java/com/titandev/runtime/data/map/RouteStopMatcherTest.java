package com.titandev.runtime.data.map;

import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.StopType;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteStopMatcherTest {

    private final List<LatLngPoint> polyline = Arrays.asList(
            new LatLngPoint(10.0000, 76.3000),
            new LatLngPoint(10.0100, 76.3000),
            new LatLngPoint(10.0200, 76.3000));

    private final PlaceCandidate origin = new PlaceCandidate(
            "osm_origin", "Origin", "Origin", 10.0000, 76.3000, StopType.STAND, null);
    private final PlaceCandidate destination = new PlaceCandidate(
            "osm_dest", "Destination", "Destination", 10.0200, 76.3000, StopType.STAND, null);

    private static OverpassStop stop(String id, String name, double lat, double lon, StopType type) {
        return new OverpassStop(id, name, lat, lon, type, "OSM", "node/" + id);
    }

    @Test
    public void match_ordersStopsByRouteProgressAndRejectsFarCandidates() {
        List<OverpassStop> candidates = Arrays.asList(
                stop("n2", "Hub Stop", 10.0150, 76.3000, StopType.MAJOR_HUB),
                stop("n1", "Mid Stop", 10.0050, 76.3000, StopType.PASSING_STOP),
                stop("n3", "Mid Stop", 10.0050, 76.3000, StopType.PASSING_STOP),
                stop("n4", "Far Stop", 10.5000, 76.3000, StopType.PASSING_STOP));

        List<CorridorStop> ordered = RouteStopMatcher.match(
                origin, destination, polyline, 2.22, 600L, candidates);

        assertEquals(4, ordered.size());
        assertEquals("Origin", ordered.get(0).stopName);
        assertEquals("Mid Stop", ordered.get(1).stopName);
        assertEquals("Hub Stop", ordered.get(2).stopName);
        assertEquals("Destination", ordered.get(3).stopName);

        // Sequence order follows the route.
        for (int i = 0; i < ordered.size(); i++) {
            assertEquals(i, ordered.get(i).sequenceOrder);
        }
        // Stops are sorted by route progress, not by Overpass order.
        assertTrue(ordered.get(1).distanceFromOriginKm < ordered.get(2).distanceFromOriginKm);
        // Far candidates are rejected.
        for (CorridorStop stop : ordered) {
            assertFalse("Far Stop".equals(stop.stopName));
        }
        // Duplicate representations of the same stop are merged.
        assertEquals(1, countNamed(ordered, "Mid Stop"));
        // Passing stops never get a stop code; the major hub gets a suggested code.
        for (CorridorStop stop : ordered) {
            if ("Mid Stop".equals(stop.stopName)) {
                assertNull(stop.stopCode);
            } else if ("Hub Stop".equals(stop.stopName)) {
                assertNotNull(stop.stopCode);
            }
        }
    }

    @Test
    public void matchUsesOverpassCoordinatesForEndpointStops() {
        List<OverpassStop> candidates = Arrays.asList(
                stop("o1", "Origin Stop", 10.0000, 76.3000, StopType.STAND),
                stop("m1", "Mid Stop", 10.0050, 76.3000, StopType.PASSING_STOP),
                stop("d1", "Destination Stop", 10.0200, 76.3000, StopType.STAND));

        List<CorridorStop> ordered = RouteStopMatcher.match(
                origin, destination, polyline, 2.22, 600L, candidates);

        assertEquals(3, ordered.size());
        assertEquals("Origin Stop", ordered.get(0).stopName);
        assertEquals("Mid Stop", ordered.get(1).stopName);
        assertEquals("Destination Stop", ordered.get(2).stopName);
        // Original OSM coordinates are preserved.
        assertEquals(10.0000, ordered.get(0).latitude, 1e-9);
        assertEquals(10.0200, ordered.get(2).latitude, 1e-9);
        // Route distance and progress are exposed for each stop.
        assertEquals(0.0, ordered.get(0).distanceFromOriginKm, 1e-9);
        assertTrue(ordered.get(1).distanceFromOriginKm > 0.0);
        // The last stop sits at the end of the route geometry.
        assertTrue(ordered.get(2).distanceFromOriginKm >= 2.22 - 1e-6);
    }

    private int countNamed(List<CorridorStop> ordered, String name) {
        int count = 0;
        for (CorridorStop stop : ordered) {
            if (name.equals(stop.stopName)) {
                count++;
            }
        }
        return count;
    }

    @Test
    public void matchWithoutCandidatesReturnsOnlySyntheticEndpoints() {
        List<CorridorStop> ordered = RouteStopMatcher.match(
                origin, destination, polyline, 2.22, 600L, null);

        assertEquals(2, ordered.size());
        assertEquals("Origin", ordered.get(0).stopName);
        assertEquals("Destination", ordered.get(1).stopName);
        assertNotNull(ordered.get(0).stopId);
        assertNotNull(ordered.get(1).stopId);
    }

    @Test
    public void matchWithStatsCountsOffRouteAndDuplicateCandidates() {
        List<OverpassStop> candidates = Arrays.asList(
                stop("on-route", "On route", 10.0050, 76.3000, StopType.PASSING_STOP),
                stop("duplicate", "On route", 10.0050, 76.3000, StopType.PASSING_STOP),
                stop("far", "Far", 10.5000, 76.3000, StopType.PASSING_STOP));

        RouteStopMatcher.MatchResult result = RouteStopMatcher.matchWithStats(
                origin, destination, polyline, 2.22, 600L, candidates);

        assertEquals(1, result.matchedRouteStopCount);
        assertEquals(1, result.rejectedOffRouteCount);
        assertEquals(1, result.deduplicatedCount);
        assertEquals(3, result.orderedStops.size());
    }

    @Test
    public void matchPreservesNearbyOppositeSideStopsAtSameRouteProgress() {
        List<OverpassStop> candidates = Arrays.asList(
                stop("near-side", "Central Stop", 10.0050, 76.3000, StopType.PASSING_STOP),
                stop("far-side", "Central Stop", 10.0050, 76.3002, StopType.PASSING_STOP));

        List<CorridorStop> ordered = RouteStopMatcher.match(
                origin, destination, polyline, 2.22, 600L, candidates);

        assertEquals(4, ordered.size());
        assertEquals("Central Stop", ordered.get(1).stopName);
        assertEquals("Central Stop", ordered.get(2).stopName);
        assertTrue(Math.abs(ordered.get(1).longitude - ordered.get(2).longitude) > 0.0001);
    }

    @Test
    public void matchCollapsesSameNamedCandidatesWithinTwelveMeters() {
        List<OverpassStop> candidates = Arrays.asList(
                stop("platform", "Main Stop", 10.0050, 76.3000, StopType.PASSING_STOP),
                stop("stop-position", "Main Stop", 10.00501, 76.30001, StopType.PASSING_STOP));

        List<CorridorStop> ordered = RouteStopMatcher.match(
                origin, destination, polyline, 2.22, 600L, candidates);

        assertEquals(3, ordered.size());
        assertEquals("Main Stop", ordered.get(1).stopName);
    }
}
