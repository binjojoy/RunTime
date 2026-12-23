package com.titandev.runtime;

import com.titandev.runtime.domain.BoardingVerifier;
import com.titandev.runtime.domain.GeoMath;
import com.titandev.runtime.domain.GpsFixFilter;
import com.titandev.runtime.domain.GpsSimulationEngine;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.RouteMatcher;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.domain.TrafficAndHaltAnalyzer;
import com.titandev.runtime.domain.TrafficEvidence;
import com.titandev.runtime.domain.TripState;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure-Java end-to-end simulation feed pipeline test:
 * deterministic engine -> GpsFixFilter -> BoardingVerifier/DepartureEvidence ->
 * RouteMatcher -> TrafficAndHaltAnalyzer (including simulator-only arrival confirmation).
 */
public class GpsSimulationPipelineTest {

    private static final double ORIGIN_LAT = 10.0000;
    private static final double DESTINATION_LAT = 10.0200;
    private static final double ROUTE_LON = 76.3000;
    private static final double STOP_RADIUS_METERS = 80.0;
    private static final long T0 = 1_700_000_000_000L;
    private static final double FIX_ACCURACY_METERS = 5.0;

    private static final List<LatLngPoint> ROUTE = Arrays.asList(
            new LatLngPoint(ORIGIN_LAT, ROUTE_LON),
            new LatLngPoint(10.0100, ROUTE_LON),
            new LatLngPoint(DESTINATION_LAT, ROUTE_LON));

    private static final class ScenarioStop {
        final int index;
        final boolean mapped;
        final double latitude;
        final double longitude;
        final StopType type;
        final boolean fareStage;
        final int dwellOverride;

        ScenarioStop(
                int index,
                boolean mapped,
                double latitude,
                double longitude,
                StopType type,
                boolean fareStage,
                int dwellOverride) {
            this.index = index;
            this.mapped = mapped;
            this.latitude = latitude;
            this.longitude = longitude;
            this.type = type;
            this.fareStage = fareStage;
            this.dwellOverride = dwellOverride;
        }
    }

    private static final class RunResult {
        boolean completed;
        boolean departed;
        boolean sawRecoveryPending;
        boolean sawApproachingStop;
        final Set<Integer> boardingDwellIndices = new LinkedHashSet<>();
        boolean sawDestinationApproach;
        boolean sawArrivalPending;
        boolean sawArrivedBeforeConfirm;
        TripState finalState;
        TripState stateAfterVehicleExit;
        boolean arrivalPendingAfterVehicleExit;
        int ticks;
    }

    private static double latAt(double fraction) {
        return ORIGIN_LAT + (DESTINATION_LAT - ORIGIN_LAT) * fraction;
    }

    private static List<ScenarioStop> mappedIntermediateScenario() {
        return Arrays.asList(
                new ScenarioStop(0, true, ORIGIN_LAT, ROUTE_LON, StopType.STAND, true, 0),
                new ScenarioStop(1, true, latAt(0.5), ROUTE_LON, StopType.MAJOR_HUB, false, 0),
                new ScenarioStop(2, true, DESTINATION_LAT, ROUTE_LON, StopType.STAND, true, 0));
    }

    private static List<ScenarioStop> unresolvedIntermediateScenario() {
        return Arrays.asList(
                new ScenarioStop(0, true, ORIGIN_LAT, ROUTE_LON, StopType.STAND, true, 0),
                new ScenarioStop(1, false, 0.0, 0.0, StopType.PASSING_STOP, false, 0),
                new ScenarioStop(2, true, DESTINATION_LAT, ROUTE_LON, StopType.STAND, true, 0));
    }

    private static BoardingVerifier.FixSample sample(
            long timestamp,
            GpsSimulationEngine.TickResult tick) {
        return new BoardingVerifier.FixSample(
                timestamp,
                tick.latitude,
                tick.longitude,
                FIX_ACCURACY_METERS,
                tick.speedKmh,
                tick.bearingDegrees);
    }

    private static RunResult runScenario(List<ScenarioStop> stops, ServiceClass serviceClass) {
        List<GpsSimulationEngine.StopSpec> stopSpecs = new ArrayList<>();
        List<BoardingVerifier.StopInput> stopInputs = new ArrayList<>();
        double originLat = stops.get(0).latitude;
        double originLon = stops.get(0).longitude;
        for (ScenarioStop stop : stops) {
            stopSpecs.add(new GpsSimulationEngine.StopSpec(
                    stop.index,
                    stop.mapped,
                    stop.latitude,
                    stop.longitude,
                    stop.type,
                    stop.fareStage,
                    stop.dwellOverride));
            double distanceKm = stop.mapped
                    ? GeoMath.haversineMeters(
                    originLat, originLon, stop.latitude, stop.longitude) / 1000.0
                    : 0.0;
            stopInputs.add(new BoardingVerifier.StopInput(
                    "stop-" + stop.index,
                    stop.mapped,
                    stop.latitude,
                    stop.longitude,
                    distanceKm));
        }

        BoardingVerifier.RouteGeometry geometry =
                BoardingVerifier.RouteGeometry.of(ROUTE, stopInputs);
        GpsSimulationEngine engine = new GpsSimulationEngine(ROUTE, stopSpecs, serviceClass);
        ServiceClassProfile profile = ServiceClassProfile.of(serviceClass);
        GpsFixFilter filter = new GpsFixFilter();
        BoardingVerifier.DepartureEvidence departureEvidence =
                new BoardingVerifier.DepartureEvidence();
        TrafficAndHaltAnalyzer analyzer =
                new TrafficAndHaltAnalyzer(STOP_RADIUS_METERS, 180L);
        RouteMatcher matcher = null;

        RunResult result = new RunResult();
        long timestamp = T0;
        GpsSimulationEngine.TickResult tick = engine.currentResult();
        BoardingVerifier.FixSample initialFix = sample(timestamp, tick);
        GpsFixFilter.FilterResult initialFilter = filter.observe(initialFix, timestamp);
        assertTrue(initialFilter.accepted);
        BoardingVerifier.VerificationResult verification = BoardingVerifier.verifyInitialFix(
                initialFix, timestamp, geometry, STOP_RADIUS_METERS);
        assertEquals(BoardingVerifier.VerificationOutcome.AT_ORIGIN, verification.outcome);
        assertEquals(0, verification.matchedStopIndex);

        // WAITING_AT_ORIGIN until sustained departure evidence is observed.
        boolean active = false;
        for (int i = 0; i < 3000 && !result.completed; i++) {
            result.ticks = i + 1;
            timestamp += 1000L;
            tick = engine.advance(1.0);
            BoardingVerifier.FixSample rawFix = sample(timestamp, tick);
            GpsFixFilter.FilterResult filtered = filter.observe(rawFix, timestamp);
            assertTrue("simulated fix must pass GpsFixFilter at tick " + i
                    + " status=" + filtered.status, filtered.accepted);
            double sanitizedSpeed = filtered.derivedSpeedKmh;
            BoardingVerifier.FixSample normalizedFix = new BoardingVerifier.FixSample(
                    rawFix.timestampMillis,
                    rawFix.latitude,
                    rawFix.longitude,
                    rawFix.accuracyMeters,
                    sanitizedSpeed,
                    rawFix.bearingDegrees);

            if (!active) {
                if (verification.outcome == BoardingVerifier.VerificationOutcome.AT_ORIGIN
                        || verification.outcome
                        == BoardingVerifier.VerificationOutcome.AT_INTERMEDIATE_STOP) {
                    com.titandev.runtime.domain.RouteSnapper.SnapResult snap =
                            geometry.snap(normalizedFix.latitude, normalizedFix.longitude);
                    boolean confirmed = departureEvidence.observe(
                            normalizedFix,
                            snap,
                            geometry,
                            BoardingVerifier.DEFAULT_SUSTAINED_DEPARTURE_SEC * 1000L,
                            BoardingVerifier.DEFAULT_MIN_DEPARTURE_SPEED_KMH,
                            BoardingVerifier.DEFAULT_MIN_DEPARTURE_DISPLACEMENT_METERS,
                            BoardingVerifier.DEFAULT_MIN_DEPARTURE_PROGRESS_METERS);
                    if (confirmed) {
                        active = true;
                        result.departed = true;
                        matcher = new RouteMatcher(ROUTE, geometry.mappedNodes);
                        assertTrue(matcher.anchorAt(0.0, timestamp));
                    }
                }
                continue;
            }

            assertNotNull(matcher);
            RouteMatcher.MatchResult match = matcher.match(
                    normalizedFix.latitude,
                    normalizedFix.longitude,
                    normalizedFix.accuracyMeters,
                    sanitizedSpeed,
                    timestamp);
            if (match.status == RouteMatcher.MatchStatus.RECOVERY_PENDING) {
                result.sawRecoveryPending = true;
                continue;
            }
            if (!match.accepted || match.offRoute) {
                continue;
            }
            com.titandev.runtime.domain.RouteSnapper.SnapResult snap = match.snap;
            Integer routeIndex = geometry.routeIndexForNearest(snap.nearestStopIndex);
            int nearestIndex = routeIndex != null ? routeIndex : -1;
            boolean validNearest = nearestIndex >= 0 && nearestIndex < stops.size();
            double distToNearest = validNearest
                    ? snap.distanceToNearestStopMeters : Double.MAX_VALUE;
            ScenarioStop nearestStop = validNearest ? stops.get(nearestIndex) : null;
            int expectedDwell = nearestStop != null
                    ? profile.expectedDwellSec(
                    nearestStop.type, nearestStop.fareStage, nearestStop.dwellOverride)
                    : 0;
            boolean isDestination = validNearest && nearestIndex == stops.size() - 1;
            boolean insideStop = validNearest && distToNearest <= STOP_RADIUS_METERS;
            boolean approachingStop =
                    distToNearest <= Math.max(STOP_RADIUS_METERS * 2.5, 150.0);

            TrafficAndHaltAnalyzer.AnalysisSnapshot analysis = analyzer.tick(
                    new TrafficAndHaltAnalyzer.TickContext(
                            1L,
                            sanitizedSpeed,
                            distToNearest,
                            expectedDwell,
                            isDestination,
                            insideStop,
                            approachingStop,
                            false,
                            TrafficEvidence.NONE));
            if (analysis.state == TripState.BOARDING_DWELL && validNearest) {
                result.boardingDwellIndices.add(nearestIndex);
            }
            if (analysis.state == TripState.APPROACHING_STOP && validNearest
                    && isDestination && insideStop) {
                result.sawDestinationApproach = true;
            }
            if (analysis.state == TripState.ARRIVAL_PENDING) {
                result.sawArrivalPending = true;
            }
            if (analysis.state == TripState.ARRIVED) {
                result.sawArrivedBeforeConfirm = true;
            }
            if (analysis.state == TripState.APPROACHING_STOP) {
                result.sawApproachingStop = true;
            }
            if (tick.completed || engine.isCompleted()) {
                result.completed = true;
                break;
            }
        }

        assertTrue("engine must complete", engine.isCompleted());
        result.finalState = analyzer.snapshot().state;
        // Real-trip arrival rule is preserved: analyzer never completes on its own.
        assertFalse(result.sawArrivedBeforeConfirm);
        assertTrue(analyzer.isArrivalPending());
        assertEquals(TripState.ARRIVAL_PENDING, result.finalState);
        // Simulator-only confirmation path after terminal dwell.
        TrafficAndHaltAnalyzer.AnalysisSnapshot confirmed = analyzer.confirmVehicleExit();
        result.stateAfterVehicleExit = confirmed.state;
        result.arrivalPendingAfterVehicleExit = analyzer.isArrivalPending();
        return result;
    }

    @Test
    public void mappedIntermediateStopPipelineReachesBoardingDwellThenPendingArrival() {
        RunResult result = runScenario(mappedIntermediateScenario(), ServiceClass.ORD);
        assertTrue(result.completed);
        assertTrue(result.departed);
        assertTrue("mapped intermediate stop should enter BOARDING_DWELL",
                result.boardingDwellIndices.contains(1));
        assertFalse(result.boardingDwellIndices.contains(2));
        assertTrue(result.sawArrivalPending);
        assertEquals(TripState.ARRIVAL_PENDING, result.finalState);
        assertEquals(TripState.ARRIVED, result.stateAfterVehicleExit);
        assertFalse(result.arrivalPendingAfterVehicleExit);
    }

    @Test
    public void unresolvedIntermediateStopNeverEntersDwellButDestinationStillCompletes() {
        RunResult result = runScenario(unresolvedIntermediateScenario(), ServiceClass.ORD);
        assertTrue(result.completed);
        assertTrue(result.departed);
        assertFalse("unresolved stop must never become a simulated geofence visit",
                result.boardingDwellIndices.contains(1));
        assertTrue(result.sawArrivalPending);
        assertEquals(TripState.ARRIVAL_PENDING, result.finalState);
        assertEquals(TripState.ARRIVED, result.stateAfterVehicleExit);
        assertFalse(result.arrivalPendingAfterVehicleExit);
    }
}
