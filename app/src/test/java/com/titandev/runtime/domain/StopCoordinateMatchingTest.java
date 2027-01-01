package com.titandev.runtime.domain;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class StopCoordinateMatchingTest {

    private static final double LAT0 = 10.0000;
    private static final double LON0 = 76.3000;

    private final List<LatLngPoint> polyline = Arrays.asList(
            new LatLngPoint(10.0000, LON0),
            new LatLngPoint(10.0200, LON0));

    private static BoardingVerifier.StopInput stop(
            String id,
            boolean hasCoordinates,
            double lat,
            double lon,
            double km,
            String status) {
        return new BoardingVerifier.StopInput(id, hasCoordinates, lat, lon, km, status);
    }

    @Test
    public void geometryExcludesUnresolvedAndConflictingStopsButKeepsApproximateAnchors() {
        List<BoardingVerifier.StopInput> stops = Arrays.asList(
                stop("origin", true, 10.0000, LON0, 0.0, "mapped_bus_stop"),
                stop("approx", true, 10.0050, LON0, 0.556, "approximate_anchor"),
                stop("unresolved", false, 0.0, 0.0, 1.112, "unresolved"),
                stop("conflict", true, 10.0150, LON0, 1.668, "route_geometry_conflict"),
                stop("dest", true, 10.0200, LON0, 2.224, "mapped_bus_stop"));

        BoardingVerifier.RouteGeometry geometry =
                BoardingVerifier.RouteGeometry.of(polyline, stops);

        assertEquals(3, geometry.mappedNodes.size());
        assertEquals(Arrays.asList(0, 1, 4), geometry.mappedRouteIndices);
        assertEquals("origin", geometry.mappedNodes.get(0).stopId);
        assertEquals("approx", geometry.mappedNodes.get(1).stopId);
        assertEquals("dest", geometry.mappedNodes.get(2).stopId);

        RouteSnapper.SnapResult nearConflict =
                geometry.snap(10.0150, LON0);
        Integer mappedRouteIndex =
                geometry.routeIndexForNearest(nearConflict.nearestStopIndex);
        assertNotNull(mappedRouteIndex);
        assertFalse("conflict stop must never become a matched stop", mappedRouteIndex == 3);
        assertFalse("unresolved stop must never become a matched stop", mappedRouteIndex == 2);
    }

    @Test
    public void approximateStopMatchesWithWidenedToleranceButIsNotSurveyGrade() {
        List<BoardingVerifier.StopInput> stops = Arrays.asList(
                stop("origin", true, 10.0000, LON0, 0.0, "mapped_bus_stop"),
                stop("approx", true, 10.0050, LON0, 0.556, "approximate_anchor"),
                stop("dest", true, 10.0200, LON0, 2.224, "mapped_bus_stop"));
        BoardingVerifier.RouteGeometry geometry =
                BoardingVerifier.RouteGeometry.of(polyline, stops);
        assertFalse(geometry.stops.get(1).coordinateQuality()
                == StopCoordinatePolicy.Quality.MAPPED);
        assertTrue(geometry.stops.get(1).coordinateQuality()
                == StopCoordinatePolicy.Quality.APPROXIMATE);

        long nowMillis = 100_000L;
        // Roughly 111 m north of the approximate stop: outside the 80 m survey-grade radius,
        // inside the 150 m approximate tolerance.
        BoardingVerifier.FixSample fix = new BoardingVerifier.FixSample(
                nowMillis - 1000L, 10.0060, LON0, 10.0, Double.NaN, Double.NaN);
        BoardingVerifier.VerificationResult result = BoardingVerifier.verifyInitialFix(
                fix, nowMillis, geometry, 80.0);
        assertEquals(BoardingVerifier.VerificationOutcome.AT_INTERMEDIATE_STOP,
                result.outcome);
        assertEquals(1, result.matchedStopIndex);

        // The same offset against a survey-grade stop stays outside the configured 80 m radius.
        List<BoardingVerifier.StopInput> mappedStops = Arrays.asList(
                stop("origin", true, 10.0000, LON0, 0.0, "mapped_bus_stop"),
                stop("mid", true, 10.0050, LON0, 0.556, "mapped_bus_stop"),
                stop("dest", true, 10.0200, LON0, 2.224, "mapped_bus_stop"));
        BoardingVerifier.RouteGeometry mappedGeometry =
                BoardingVerifier.RouteGeometry.of(polyline, mappedStops);
        BoardingVerifier.VerificationResult mappedResult =
                BoardingVerifier.verifyInitialFix(fix, nowMillis, mappedGeometry, 80.0);
        assertEquals(BoardingVerifier.VerificationOutcome.ELSEWHERE_ALONG_ROUTE,
                mappedResult.outcome);
        assertEquals(-1, mappedResult.matchedStopIndex);
    }

    @Test
    public void routeSnapperSkipsUnresolvedAndConflictingNodesWithValidCoordinates() {
        List<RouteSnapper.StopNode> nodes = Arrays.asList(
                new RouteSnapper.StopNode("unresolved", 10.0050, LON0, 0.556, "unresolved"),
                new RouteSnapper.StopNode("conflict", 10.0060, LON0, 0.667,
                        "route_geometry_conflict"),
                new RouteSnapper.StopNode("mapped", 10.0070, LON0, 0.778, "mapped_bus_stop"));

        RouteSnapper.SnapResult snap = RouteSnapper.snap(
                10.0050, LON0, polyline, nodes);
        assertEquals(2, snap.nearestStopIndex);
        assertFalse(snap.offRoute);
    }

    @Test
    public void invalidFixAndInvalidStopCoordinatesAreRejected() {
        assertEquals(BoardingVerifier.FixQuality.INVALID_COORDINATES,
                BoardingVerifier.checkFreshnessAndAccuracy(
                        new BoardingVerifier.FixSample(1000L, 0.0, 0.0, 10.0, 0.0, 0.0),
                        2000L));
        assertTrue(Double.isNaN(BoardingVerifier.bearingDegrees(0.0, 0.0, 10.0, 76.3)));
        RouteSnapper.SnapResult invalidSnap = RouteSnapper.snap(
                0.0, 0.0, polyline,
                Arrays.asList(new RouteSnapper.StopNode(
                        "origin", 10.0, LON0, 0.0, "mapped_bus_stop")));
        assertEquals(-1, invalidSnap.nearestStopIndex);
        assertTrue(invalidSnap.offRoute);
    }

    @Test
    public void stopAlightDecisionRejectsConflictAndUnresolvedButAllowsApproximate() {
        StopAlightDecision.Result approximate = StopAlightDecision.evaluate(
                alightInput("approximate_anchor"));
        assertTrue(approximate.confirmsAlighting());
        assertEquals(StopAlightDecision.Reason.MATCHED_INTERMEDIATE_STOP, approximate.reason);

        StopAlightDecision.Result conflict = StopAlightDecision.evaluate(
                alightInput("route_geometry_conflict"));
        assertEquals(StopAlightDecision.Reason.STOP_NOT_MAPPED, conflict.reason);
        assertFalse(conflict.confirmsAlighting());

        StopAlightDecision.Result unresolved = StopAlightDecision.evaluate(
                alightInput("unresolved"));
        assertEquals(StopAlightDecision.Reason.STOP_NOT_MAPPED, unresolved.reason);
    }

    private static StopAlightDecision.Input alightInput(String status) {
        StopAlightDecision.Input input = new StopAlightDecision.Input();
        input.sessionActive = true;
        input.journeyStatus = JourneyStatus.ACTIVE;
        input.gpsAvailable = true;
        input.trackingQuality = TrackingQuality.OK;
        input.accuracyMeters = 10.0;
        input.stopCount = 3;
        input.matchedStopIndex = 1;
        input.distanceToMatchedStopMeters = 110.0;
        input.stopRadiusMeters = 80.0;
        input.matchedStopHasCoordinates = true;
        input.matchedStopCoordinateStatus = status;
        input.insideStopIndex = 1;
        input.activeStopLogStopIndex = 1;
        input.boardingStopIndex = 0;
        input.lastReachedStopIndex = 0;
        input.speedKmh = 0.0;
        input.analyzerState = TripState.BOARDING_DWELL;
        input.currentHaltDurationSec = 10L;
        return input;
    }
}
