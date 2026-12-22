package com.titandev.runtime;

import com.titandev.runtime.domain.JourneyDetectionEngine;
import com.titandev.runtime.domain.LatLngPoint;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class JourneyDetectionEngineTest {

    private static final double LON = 76.0;

    @Test
    public void walkingWithoutVehicleEvidenceIsRejected() {
        JourneyDetectionEngine.Evidence evidence = new JourneyDetectionEngine.Evidence(
                samplesAlongRoute(10.0005, 10.0295, 13, 20_000L, LON),
                false,
                240_000L,
                0L,
                false);
        JourneyDetectionEngine.Result result = JourneyDetectionEngine.detect(
                evidence, Collections.singletonList(route()));
        assertFalse(result.accepted);
        assertEquals(JourneyDetectionEngine.RejectionReason.NOT_IN_VEHICLE, result.reason);
    }

    @Test
    public void walkingDominantVehicleWindowIsRejected() {
        JourneyDetectionEngine.Evidence evidence = new JourneyDetectionEngine.Evidence(
                samplesAlongRoute(10.0005, 10.0295, 13, 20_000L, LON),
                true,
                240_000L,
                120_000L,
                false);
        JourneyDetectionEngine.Result result = JourneyDetectionEngine.detect(
                evidence, Collections.singletonList(route()));
        assertFalse(result.accepted);
        assertEquals(JourneyDetectionEngine.RejectionReason.WALKING_DOMINANT, result.reason);
    }

    @Test
    public void validForwardBusJourneyProducesCandidate() {
        JourneyDetectionEngine.Evidence evidence = new JourneyDetectionEngine.Evidence(
                samplesAlongRoute(10.0005, 10.0295, 13, 20_000L, LON),
                true,
                240_000L,
                0L,
                false);
        JourneyDetectionEngine.Result result = JourneyDetectionEngine.detect(
                evidence, Collections.singletonList(route()));
        assertTrue(result.accepted);
        assertEquals(JourneyDetectionEngine.RejectionReason.NONE, result.reason);
        JourneyDetectionEngine.Suggestion suggestion = result.suggestion;
        assertNotNull(suggestion);
        assertEquals("route-forward", suggestion.routeId);
        assertEquals("stop-0", suggestion.originStopId);
        assertEquals("stop-3", suggestion.destinationStopId);
        assertEquals(13, suggestion.sampleCount);
        assertTrue(suggestion.confidence >= JourneyDetectionEngine.MIN_CONFIDENCE);
        assertTrue(suggestion.avgSpeedKmh > 10.0);
        assertTrue(suggestion.movingSec > 0L);
    }

    @Test
    public void oppositeDirectionIsRejected() {
        JourneyDetectionEngine.Evidence evidence = new JourneyDetectionEngine.Evidence(
                samplesAlongRoute(10.0295, 10.0005, 13, 20_000L, LON),
                true,
                240_000L,
                0L,
                false);
        JourneyDetectionEngine.Result result = JourneyDetectionEngine.detect(
                evidence, Collections.singletonList(route()));
        assertFalse(result.accepted);
        assertEquals(JourneyDetectionEngine.RejectionReason.OPPOSITE_DIRECTION, result.reason);
    }

    @Test
    public void unrelatedOffRouteVehicleJourneyIsRejected() {
        JourneyDetectionEngine.Evidence evidence = new JourneyDetectionEngine.Evidence(
                samplesAlongRoute(10.0005, 10.0295, 13, 20_000L, 76.02),
                true,
                240_000L,
                0L,
                false);
        JourneyDetectionEngine.Result result = JourneyDetectionEngine.detect(
                evidence, Collections.singletonList(route()));
        assertFalse(result.accepted);
        assertEquals(JourneyDetectionEngine.RejectionReason.NO_ROUTE_MATCH, result.reason);
    }

    @Test
    public void implausiblyFastVehicleJourneyIsRejected() {
        JourneyDetectionEngine.Evidence evidence = new JourneyDetectionEngine.Evidence(
                samplesAlongRoute(10.0, 10.05, 10, 20_000L, LON),
                true,
                180_000L,
                0L,
                false);
        JourneyDetectionEngine.Result result = JourneyDetectionEngine.detect(
                evidence, Collections.singletonList(route()));
        assertFalse(result.accepted);
        assertEquals(JourneyDetectionEngine.RejectionReason.UNRELATED_VEHICLE, result.reason);
    }

    @Test
    public void shortMovementWindowIsRejected() {
        JourneyDetectionEngine.Evidence evidence = new JourneyDetectionEngine.Evidence(
                samplesAlongRoute(10.0005, 10.0040, 4, 20_000L, LON),
                true,
                60_000L,
                0L,
                false);
        JourneyDetectionEngine.Result result = JourneyDetectionEngine.detect(
                evidence, Collections.singletonList(route()));
        assertFalse(result.accepted);
        assertEquals(JourneyDetectionEngine.RejectionReason.INSUFFICIENT_DURATION,
                result.reason);
    }

    @Test
    public void weakMovementEvidenceIsRejected() {
        JourneyDetectionEngine.Evidence evidence = new JourneyDetectionEngine.Evidence(
                samplesAlongRoute(10.0005, 10.0010, 13, 20_000L, LON),
                true,
                240_000L,
                0L,
                false);
        JourneyDetectionEngine.Result result = JourneyDetectionEngine.detect(
                evidence, Collections.singletonList(route()));
        assertFalse(result.accepted);
        assertEquals(JourneyDetectionEngine.RejectionReason.INSUFFICIENT_ROUTE_PROGRESS,
                result.reason);
    }

    @Test
    public void choosesSavedRouteMatchingDirection() {
        JourneyDetectionEngine.Route reverse = new JourneyDetectionEngine.Route(
                "route-reverse",
                "Reverse",
                Arrays.asList(new LatLngPoint(10.05, LON), new LatLngPoint(10.0, LON)),
                reverseStops());
        JourneyDetectionEngine.Evidence evidence = new JourneyDetectionEngine.Evidence(
                samplesAlongRoute(10.0005, 10.0295, 13, 20_000L, LON),
                true,
                240_000L,
                0L,
                false);
        JourneyDetectionEngine.Result result = JourneyDetectionEngine.detect(
                evidence, Arrays.asList(reverse, route()));
        assertTrue(result.accepted);
        assertNotNull(result.suggestion);
        assertEquals("route-forward", result.suggestion.routeId);
    }

    private static JourneyDetectionEngine.Route route() {
        return new JourneyDetectionEngine.Route(
                "route-forward",
                "Forward route",
                Arrays.asList(new LatLngPoint(10.0, LON), new LatLngPoint(10.05, LON)),
                stops());
    }

    private static List<JourneyDetectionEngine.Stop> stops() {
        List<JourneyDetectionEngine.Stop> stops = new ArrayList<>();
        for (int i = 0; i <= 5; i++) {
            stops.add(new JourneyDetectionEngine.Stop(
                    "stop-" + i,
                    "Stop " + i,
                    null,
                    true,
                    10.0 + i * 0.01,
                    LON,
                    i * 1.112));
        }
        return stops;
    }

    private static List<JourneyDetectionEngine.Stop> reverseStops() {
        List<JourneyDetectionEngine.Stop> stops = new ArrayList<>();
        for (int i = 5; i >= 0; i--) {
            int routeOrder = 5 - i;
            stops.add(new JourneyDetectionEngine.Stop(
                    "stop-" + i,
                    "Stop " + i,
                    null,
                    true,
                    10.0 + i * 0.01,
                    LON,
                    routeOrder * 1.112));
        }
        return stops;
    }

    private static List<JourneyDetectionEngine.Fix> samplesAlongRoute(
            double startLat,
            double endLat,
            int count,
            long intervalMillis,
            double longitude) {
        List<JourneyDetectionEngine.Fix> samples = new ArrayList<>();
        long baseTime = 1_700_000_000_000L;
        for (int i = 0; i < count; i++) {
            double fraction = count > 1 ? (double) i / (double) (count - 1) : 0.0;
            double latitude = startLat + (endLat - startLat) * fraction;
            samples.add(new JourneyDetectionEngine.Fix(
                    baseTime + i * intervalMillis,
                    latitude,
                    longitude,
                    10.0));
        }
        return samples;
    }
}
