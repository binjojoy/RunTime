package com.titandev.runtime;

import com.titandev.runtime.domain.GpsSimulationEngine;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.domain.TrafficAndHaltAnalyzer;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure-Java deterministic tests for the FIX 12 GPS simulation engine.
 */
public class GpsSimulationEngineTest {

    private static final double ORIGIN_LAT = 10.0000;
    private static final double DESTINATION_LAT = 10.0200;
    private static final double ROUTE_LON = 76.3000;

    private static List<LatLngPoint> straightRoute() {
        return Arrays.asList(
                new LatLngPoint(ORIGIN_LAT, ROUTE_LON),
                new LatLngPoint(10.0100, ROUTE_LON),
                new LatLngPoint(DESTINATION_LAT, ROUTE_LON));
    }

    private static double latAtFraction(double fraction) {
        return ORIGIN_LAT + (DESTINATION_LAT - ORIGIN_LAT) * fraction;
    }

    private static GpsSimulationEngine.StopSpec stop(
            int index,
            double fraction,
            boolean mapped,
            StopType type,
            boolean fareStage,
            int dwellOverride) {
        return new GpsSimulationEngine.StopSpec(
                index,
                mapped,
                mapped ? latAtFraction(fraction) : 0.0,
                mapped ? ROUTE_LON : 0.0,
                type,
                fareStage,
                dwellOverride);
    }

    private static List<GpsSimulationEngine.StopSpec> originAndDestination() {
        return Arrays.asList(
                stop(0, 0.0, true, StopType.STAND, true, 0),
                stop(1, 1.0, true, StopType.STAND, true, 0));
    }

    private static GpsSimulationEngine engine(ServiceClass serviceClass) {
        return new GpsSimulationEngine(straightRoute(), originAndDestination(), serviceClass);
    }

    @Test
    public void startsStationaryAtOriginWithValidGeometry() {
        GpsSimulationEngine engine = engine(ServiceClass.ORD);

        assertTrue(engine.isValid());
        assertTrue(engine.getTotalLengthMeters() > 2000.0);
        assertEquals(0.0, engine.getDistanceAlongRouteMeters(), 1e-9);
        assertEquals(GpsSimulationEngine.Phase.STOPPED, engine.getPhase());
        assertFalse(engine.isCompleted());

        GpsSimulationEngine.TickResult first = engine.currentResult();
        assertEquals(0.0, first.speedKmh, 1e-9);
        assertEquals(ORIGIN_LAT, first.latitude, 1e-6);
        assertEquals(ROUTE_LON, first.longitude, 1e-6);
        assertFalse(first.completed);
        assertTrue(first.arrivedStopIndices.isEmpty());
    }

    @Test
    public void acceleratesCruisesAndBrakesInsteadOfConstantSpeed() {
        GpsSimulationEngine engine = engine(ServiceClass.ORD);
        double cruise = engine.getCruiseSpeedKmh();
        assertEquals(60.0 * ServiceClassProfile.of(ServiceClass.ORD).getCruiseFactor(),
                cruise, 1e-9);

        double firstSpeed = -1.0;
        double maxSpeed = 0.0;
        boolean sawAccelerating = false;
        boolean sawCruising = false;
        boolean sawDecelerating = false;
        boolean sawMovingBelowCruise = false;
        double previousSpeed = 0.0;

        for (int i = 0; i < 1200 && !engine.isCompleted(); i++) {
            GpsSimulationEngine.TickResult tick = engine.advance(1.0);
            if (i == 0) {
                firstSpeed = tick.speedKmh;
            }
            assertTrue("speed must never exceed the service-class cruise cap",
                    tick.speedKmh <= cruise + 1e-6);
            maxSpeed = Math.max(maxSpeed, tick.speedKmh);
            if (tick.phase == GpsSimulationEngine.Phase.ACCELERATING) {
                sawAccelerating = true;
            }
            if (tick.phase == GpsSimulationEngine.Phase.CRUISING) {
                sawCruising = true;
            }
            if (tick.phase == GpsSimulationEngine.Phase.DECELERATING) {
                sawDecelerating = true;
            }
            if (tick.speedKmh > 0.0 && tick.speedKmh < cruise - 1e-6) {
                sawMovingBelowCruise = true;
            }
            if (tick.arrivedStopIndices.contains(1)) {
                assertEquals(0.0, tick.speedKmh, 1e-9);
            }
            previousSpeed = tick.speedKmh;
        }

        // First one-second tick accelerates from rest rather than starting at cruise speed.
        assertEquals(GpsSimulationEngine.ACCELERATION_MPS2 * 3.6, firstSpeed, 1e-6);
        assertTrue(firstSpeed > 0.0 && firstSpeed < cruise);
        assertTrue(sawAccelerating);
        assertTrue(sawCruising);
        assertTrue(sawDecelerating);
        assertTrue(sawMovingBelowCruise);
        assertEquals(cruise, maxSpeed, 1e-6);
        assertTrue(engine.isCompleted());
        assertEquals(0.0, previousSpeed, 1e-9);
    }

    @Test
    public void cruiseCapRespectsAllSixServiceClasses() {
        for (ServiceClass serviceClass : ServiceClass.values()) {
            ServiceClassProfile profile = ServiceClassProfile.of(serviceClass);
            double expectedCruise = Math.max(
                    GpsSimulationEngine.MIN_CRUISE_SPEED_KMH,
                    Math.min(GpsSimulationEngine.MAX_CRUISE_SPEED_KMH,
                            GpsSimulationEngine.BASE_CRUISE_SPEED_KMH
                                    * profile.getCruiseFactor()));
            GpsSimulationEngine engine = engine(serviceClass);
            assertEquals(expectedCruise, engine.getCruiseSpeedKmh(), 1e-9);
            assertTrue(engine.getCruiseSpeedKmh() >= GpsSimulationEngine.MIN_CRUISE_SPEED_KMH);
            assertTrue(engine.getCruiseSpeedKmh() <= GpsSimulationEngine.MAX_CRUISE_SPEED_KMH);

            double observedMax = 0.0;
            for (int i = 0; i < 200; i++) {
                GpsSimulationEngine.TickResult tick = engine.advance(1.0);
                observedMax = Math.max(observedMax, tick.speedKmh);
            }
            assertEquals(expectedCruise, observedMax, 0.05);
        }
    }

    @Test
    public void intermediateMappedStopBrakesDwellsStationaryAndResumes() {
        List<GpsSimulationEngine.StopSpec> stops = Arrays.asList(
                stop(0, 0.0, true, StopType.STAND, true, 0),
                stop(1, 0.5, true, StopType.STAND, true, 0),
                stop(2, 1.0, true, StopType.STAND, true, 0));
        GpsSimulationEngine engine = new GpsSimulationEngine(
                straightRoute(), stops, ServiceClass.ORD);
        double expectedDwell = ServiceClassProfile.of(ServiceClass.ORD)
                .expectedDwellSec(StopType.STAND, true, 0);
        double stopLat = latAtFraction(0.5);

        int arrivalTick = -1;
        int stationaryTicksAfterArrival = 0;
        int ticksAfterDwell = 0;
        boolean sawDecelerating = false;
        boolean resumedMoving = false;
        double speedJustBeforeArrival = 0.0;
        double previousSpeed = 0.0;

        for (int i = 0; i < 1200 && !engine.isCompleted(); i++) {
            GpsSimulationEngine.TickResult tick = engine.advance(1.0);
            if (tick.arrivedStopIndices.contains(1)) {
                arrivalTick = i;
                speedJustBeforeArrival = previousSpeed;
                assertEquals(0.0, tick.speedKmh, 1e-9);
                assertEquals(GpsSimulationEngine.Phase.STOP_DWELL, tick.phase);
                assertEquals(stopLat, tick.latitude, 1e-4);
                assertEquals(ROUTE_LON, tick.longitude, 1e-6);
            }
            if (arrivalTick < 0 && tick.phase == GpsSimulationEngine.Phase.DECELERATING) {
                sawDecelerating = true;
            }
            if (arrivalTick >= 0 && i > arrivalTick) {
                if (tick.arrivedStopIndices.isEmpty()
                        && tick.phase == GpsSimulationEngine.Phase.STOP_DWELL) {
                    if (tick.speedKmh == 0.0) {
                        stationaryTicksAfterArrival++;
                        assertEquals(stopLat, tick.latitude, 1e-4);
                    }
                } else if (tick.speedKmh > 0.0) {
                    resumedMoving = true;
                }
            }
            if (arrivalTick >= 0 && i > arrivalTick && resumedMoving) {
                ticksAfterDwell++;
            }
            previousSpeed = tick.speedKmh;
        }

        assertTrue("expected the intermediate stop to produce an arrival event", arrivalTick >= 0);
        assertTrue("expected braking phase before arriving at the intermediate stop",
                sawDecelerating);
        assertTrue("arrival should have braked below cruise speed",
                speedJustBeforeArrival > 0.0
                        && speedJustBeforeArrival < engine.getCruiseSpeedKmh());
        // Arrival tick is stationary; the engine dwells for the class default dwell seconds.
        assertEquals((int) expectedDwell - 1, stationaryTicksAfterArrival);
        assertTrue(resumedMoving);
        assertTrue(ticksAfterDwell > 0);
        assertTrue(engine.isCompleted());
    }

    @Test
    public void stopDwellOverrideIsHonored() {
        List<GpsSimulationEngine.StopSpec> stops = Arrays.asList(
                stop(0, 0.0, true, StopType.STAND, true, 0),
                stop(1, 0.5, true, StopType.STAND, true, 11),
                stop(2, 1.0, true, StopType.STAND, true, 0));
        GpsSimulationEngine engine = new GpsSimulationEngine(
                straightRoute(), stops, ServiceClass.ORD);
        int arrivalTick = -1;
        int stationaryAfterArrival = 0;
        for (int i = 0; i < 1200 && !engine.isCompleted(); i++) {
            GpsSimulationEngine.TickResult tick = engine.advance(1.0);
            if (tick.arrivedStopIndices.contains(1)) {
                arrivalTick = i;
                continue;
            }
            if (arrivalTick >= 0 && i > arrivalTick && tick.speedKmh == 0.0
                    && tick.phase == GpsSimulationEngine.Phase.STOP_DWELL) {
                stationaryAfterArrival++;
            }
            if (arrivalTick >= 0 && tick.speedKmh > 0.0) {
                break;
            }
        }
        assertTrue(arrivalTick >= 0);
        assertEquals(10, stationaryAfterArrival);
    }

    @Test
    public void terminalDwellCompletesOnceAndFurtherTicksAreInert() {
        GpsSimulationEngine engine = engine(ServiceClass.ORD);
        int arrivalTick = -1;
        int completedTick = -1;
        int arrivalEvents = 0;
        double arrivalDistance = -1.0;
        double arrivalLat = 0.0;
        double arrivalLon = 0.0;

        for (int i = 0; i < 1200; i++) {
            GpsSimulationEngine.TickResult tick = engine.advance(1.0);
            if (tick.arrivedStopIndices.contains(1)) {
                arrivalEvents++;
                arrivalTick = i;
                arrivalDistance = tick.distanceAlongRouteMeters;
                arrivalLat = tick.latitude;
                arrivalLon = tick.longitude;
                assertTrue(tick.completed == engine.isCompleted());
            }
            if (arrivalTick >= 0 && i > arrivalTick && !tick.completed) {
                assertEquals(0.0, tick.speedKmh, 1e-9);
                assertEquals(GpsSimulationEngine.Phase.TERMINAL_DWELL, tick.phase);
                assertEquals(arrivalDistance, tick.distanceAlongRouteMeters, 1e-9);
                assertEquals(arrivalLat, tick.latitude, 1e-9);
                assertEquals(arrivalLon, tick.longitude, 1e-9);
            }
            if (tick.completed) {
                completedTick = i;
                assertEquals(GpsSimulationEngine.Phase.COMPLETED, tick.phase);
                assertEquals(0.0, tick.speedKmh, 1e-9);
                break;
            }
        }

        assertEquals(1, arrivalEvents);
        assertTrue(arrivalTick >= 0);
        assertTrue(completedTick >= 0);
        assertTrue("terminal dwell must wait for the analyzer's sustained arrival confirmation",
                completedTick - arrivalTick >= TrafficAndHaltAnalyzer.ARRIVAL_DWELL_CONFIRM_SEC);
        assertTrue(engine.isCompleted());

        // No duplicate event or movement after completion.
        GpsSimulationEngine.TickResult after = engine.advance(1.0);
        assertTrue(after.completed);
        assertEquals(GpsSimulationEngine.Phase.COMPLETED, after.phase);
        assertEquals(0.0, after.speedKmh, 1e-9);
        assertTrue(after.arrivedStopIndices.isEmpty());
        assertEquals(arrivalDistance, after.distanceAlongRouteMeters, 1e-9);

        GpsSimulationEngine.TickResult again = engine.advance(10.0);
        assertTrue(again.completed);
        assertTrue(again.arrivedStopIndices.isEmpty());
        assertEquals(arrivalDistance, again.distanceAlongRouteMeters, 1e-9);
    }

    @Test
    public void stopEligibilityFollowsSelectedServiceClass() {
        List<GpsSimulationEngine.StopSpec> stops = Arrays.asList(
                stop(0, 0.0, true, StopType.STAND, true, 0),
                stop(1, 0.125, true, StopType.STAND, false, 0),
                stop(2, 0.25, true, StopType.MAJOR_HUB, false, 0),
                stop(3, 0.375, true, StopType.PASSING_STOP, false, 0),
                stop(4, 0.5, true, StopType.PASSING_STOP, true, 0),
                stop(5, 0.625, false, StopType.PASSING_STOP, false, 0),
                stop(6, 1.0, true, StopType.STAND, true, 0));

        assertEquals(Arrays.asList(1, 2, 3, 4, 6),
                simulateArrivalOrder(stops, ServiceClass.ORD));
        assertEquals(Arrays.asList(1, 2, 4, 6),
                simulateArrivalOrder(stops, ServiceClass.FSLS));
        assertEquals(Arrays.asList(1, 2, 4, 6),
                simulateArrivalOrder(stops, ServiceClass.LS));
        assertEquals(Arrays.asList(1, 2, 6),
                simulateArrivalOrder(stops, ServiceClass.FP));
        assertEquals(Arrays.asList(1, 2, 6),
                simulateArrivalOrder(stops, ServiceClass.TT));
        assertEquals(Arrays.asList(1, 2, 6),
                simulateArrivalOrder(stops, ServiceClass.SF));

        GpsSimulationEngine ord = new GpsSimulationEngine(straightRoute(), stops, ServiceClass.ORD);
        assertEquals(5, ord.getPlannedStopCount());
        GpsSimulationEngine fsls = new GpsSimulationEngine(straightRoute(), stops, ServiceClass.FSLS);
        assertEquals(4, fsls.getPlannedStopCount());
        GpsSimulationEngine sf = new GpsSimulationEngine(straightRoute(), stops, ServiceClass.SF);
        assertEquals(3, sf.getPlannedStopCount());
    }

    private static List<Integer> simulateArrivalOrder(
            List<GpsSimulationEngine.StopSpec> stops, ServiceClass serviceClass) {
        GpsSimulationEngine engine = new GpsSimulationEngine(straightRoute(), stops, serviceClass);
        List<Integer> arrived = new ArrayList<>();
        for (int i = 0; i < 5000 && !engine.isCompleted(); i++) {
            GpsSimulationEngine.TickResult tick = engine.advance(1.0);
            arrived.addAll(tick.arrivedStopIndices);
        }
        assertTrue("simulation should complete for " + serviceClass, engine.isCompleted());
        return arrived;
    }

    @Test
    public void unresolvedStopsNeverProduceSimulatedVisits() {
        List<GpsSimulationEngine.StopSpec> stops = Arrays.asList(
                stop(0, 0.0, true, StopType.STAND, true, 0),
                stop(1, 0.25, false, StopType.MAJOR_HUB, false, 0),
                stop(2, 0.5, false, StopType.PASSING_STOP, false, 0),
                stop(3, 1.0, true, StopType.STAND, true, 0));
        GpsSimulationEngine engine = new GpsSimulationEngine(
                straightRoute(), stops, ServiceClass.ORD);
        // Origin is not a mid-route stop; both unresolved stops are skipped; only mapped
        // destination remains as the terminal stop.
        assertEquals(1, engine.getPlannedStopCount());
        List<Integer> arrived = new ArrayList<>();
        for (int i = 0; i < 2000 && !engine.isCompleted(); i++) {
            GpsSimulationEngine.TickResult tick = engine.advance(1.0);
            arrived.addAll(tick.arrivedStopIndices);
        }
        assertEquals(Collections.singletonList(3), arrived);
        assertFalse(arrived.contains(1));
        assertFalse(arrived.contains(2));
        assertTrue(engine.isCompleted());
    }

    @Test
    public void unresolvedDestinationStillTerminatesAfterTerminalDwellWithoutVisitEvent() {
        List<GpsSimulationEngine.StopSpec> stops = Arrays.asList(
                stop(0, 0.0, true, StopType.STAND, true, 0),
                stop(1, 0.5, true, StopType.STAND, true, 0),
                stop(2, 1.0, false, StopType.STAND, true, 0));
        GpsSimulationEngine engine = new GpsSimulationEngine(
                straightRoute(), stops, ServiceClass.ORD);
        List<Integer> arrived = new ArrayList<>();
        int completedTick = -1;
        for (int i = 0; i < 2000; i++) {
            GpsSimulationEngine.TickResult tick = engine.advance(1.0);
            arrived.addAll(tick.arrivedStopIndices);
            if (tick.completed) {
                completedTick = i;
                break;
            }
        }
        assertEquals(Collections.singletonList(1), arrived);
        assertTrue(engine.isCompleted());
        assertTrue(completedTick > 0);
    }

    @Test
    public void invalidShortAndDegenerateGeometryIsHandledDeterministically() {
        List<GpsSimulationEngine.StopSpec> stops = originAndDestination();
        assertFalse(new GpsSimulationEngine(null, stops, ServiceClass.ORD).isValid());
        assertFalse(new GpsSimulationEngine(Collections.<LatLngPoint>emptyList(), stops,
                ServiceClass.ORD).isValid());
        assertFalse(new GpsSimulationEngine(
                Collections.singletonList(new LatLngPoint(ORIGIN_LAT, ROUTE_LON)),
                stops, ServiceClass.ORD).isValid());
        assertFalse(new GpsSimulationEngine(
                Arrays.asList(
                        new LatLngPoint(ORIGIN_LAT, ROUTE_LON),
                        new LatLngPoint(ORIGIN_LAT + 0.00001, ROUTE_LON)),
                stops, ServiceClass.ORD).isValid());

        GpsSimulationEngine invalid = new GpsSimulationEngine(
                Collections.<LatLngPoint>emptyList(), stops, ServiceClass.ORD);
        GpsSimulationEngine.TickResult result = invalid.advance(1.0);
        assertEquals(0.0, result.speedKmh, 1e-9);
        assertFalse(result.completed);
        assertTrue(result.arrivedStopIndices.isEmpty());
        assertEquals(0, invalid.getPlannedStopCount());
        assertFalse(invalid.advance(1.0).completed);
    }

    @Test
    public void closelySpacedAndRepeatedGeometryVisitsStopsWithoutStalling() {
        List<LatLngPoint> routeWithDuplicates = Arrays.asList(
                new LatLngPoint(ORIGIN_LAT, ROUTE_LON),
                new LatLngPoint(ORIGIN_LAT, ROUTE_LON),
                new LatLngPoint(10.0050, ROUTE_LON),
                new LatLngPoint(10.0050, ROUTE_LON),
                new LatLngPoint(10.0055, ROUTE_LON),
                new LatLngPoint(DESTINATION_LAT, ROUTE_LON));
        List<GpsSimulationEngine.StopSpec> stops = Arrays.asList(
                new GpsSimulationEngine.StopSpec(
                        0, true, ORIGIN_LAT, ROUTE_LON, StopType.STAND, true, 0),
                new GpsSimulationEngine.StopSpec(
                        1, true, 10.0050, ROUTE_LON, StopType.MAJOR_HUB, false, 0),
                new GpsSimulationEngine.StopSpec(
                        2, true, 10.0055, ROUTE_LON, StopType.STAND, false, 0),
                new GpsSimulationEngine.StopSpec(
                        3, true, DESTINATION_LAT, ROUTE_LON, StopType.STAND, true, 0));
        GpsSimulationEngine engine = new GpsSimulationEngine(
                routeWithDuplicates, stops, ServiceClass.ORD);
        assertTrue(engine.isValid());
        assertTrue(engine.getPlannedStopCount() >= 3);
        List<Integer> arrived = new ArrayList<>();
        for (int i = 0; i < 2000 && !engine.isCompleted(); i++) {
            arrived.addAll(engine.advance(1.0).arrivedStopIndices);
        }
        assertTrue(engine.isCompleted());
        assertTrue(arrived.contains(1));
        assertTrue(arrived.contains(2));
        assertTrue(arrived.contains(3));
        assertTrue(arrived.indexOf(1) < arrived.indexOf(2));
        assertTrue(arrived.indexOf(2) < arrived.indexOf(3));
    }

    @Test
    public void replayIsDeterministicTickForTick() {
        GpsSimulationEngine first = engine(ServiceClass.LS);
        GpsSimulationEngine second = engine(ServiceClass.LS);
        for (int i = 0; i < 150; i++) {
            GpsSimulationEngine.TickResult a = first.advance(1.0);
            GpsSimulationEngine.TickResult b = second.advance(1.0);
            assertEquals(a.distanceAlongRouteMeters, b.distanceAlongRouteMeters, 0.0);
            assertEquals(a.latitude, b.latitude, 0.0);
            assertEquals(a.longitude, b.longitude, 0.0);
            assertEquals(a.bearingDegrees, b.bearingDegrees, 0.0);
            assertEquals(a.speedKmh, b.speedKmh, 0.0);
            assertEquals(a.phase, b.phase);
            assertEquals(a.completed, b.completed);
            assertEquals(a.arrivedStopIndices, b.arrivedStopIndices);
        }
    }
}
