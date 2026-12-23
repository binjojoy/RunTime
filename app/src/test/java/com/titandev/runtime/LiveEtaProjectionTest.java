package com.titandev.runtime;

import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.EtaPredictionEngine;
import com.titandev.runtime.domain.HistoricalObservationValidator;
import com.titandev.runtime.domain.LiveEtaProjection;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;
import com.titandev.runtime.domain.StableSpeedEstimator;
import com.titandev.runtime.domain.StopProgressStatus;
import com.titandev.runtime.domain.StopType;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LiveEtaProjectionTest {

    private static final long START = 1_700_000_000_000L;
    private static final int DAY_OF_WEEK = 2;
    private static final int DEPARTURE_MINUTE = 510;

    // LS (cruise 0.75, default dwell 40 s) baseline for map offsets 0, 600, 1200 s.
    private static final long BASE_REACH_1 = START + 800_000L;
    private static final long BASE_LEAVE_1 = START + 840_000L;
    private static final long BASE_REACH_2 = START + 1_640_000L;

    @Test
    public void coldStart_usesProtectedServiceClassBaselineWithoutMutatingIt() {
        LiveEtaProjection.Input input = baseInput(ServiceClass.LS, START);
        long[] reachCopy = input.initialExpectedReachMillis.clone();
        long[] leaveCopy = input.initialExpectedLeaveMillis.clone();

        LiveEtaProjection.Result result = LiveEtaProjection.project(input);

        assertEquals(3, result.stops.size());
        assertEquals(START, result.stops.get(0).liveReachMillis);
        assertEquals(BASE_REACH_1, result.stops.get(1).liveReachMillis);
        assertEquals(BASE_LEAVE_1, result.stops.get(1).liveLeaveMillis);
        assertEquals(BASE_REACH_2, result.stops.get(2).liveReachMillis);
        assertEquals(BASE_REACH_2, result.destinationArrivalMillis);
        assertEquals(EtaEstimateSource.SERVICE_CLASS_BASELINE, result.destinationSource);
        assertEquals(LiveEtaProjection.BASELINE_CONFIDENCE, result.destinationConfidence, 1e-9);
        assertEquals(BASE_REACH_1, result.stops.get(1).baselineReachMillis);
        assertEquals(BASE_LEAVE_1, result.stops.get(1).baselineLeaveMillis);
        assertArrayEqualsLong(reachCopy, input.initialExpectedReachMillis);
        assertArrayEqualsLong(leaveCopy, input.initialExpectedLeaveMillis);
    }

    @Test
    public void allSixServiceClassesKeepTheirBaselineFactorsAndDwellsInProjection() {
        assertEquals(0.62, ServiceClassProfile.of(ServiceClass.ORD).getCruiseFactor(), 0.0);
        assertEquals(0.72, ServiceClassProfile.of(ServiceClass.FSLS).getCruiseFactor(), 0.0);
        assertEquals(0.75, ServiceClassProfile.of(ServiceClass.LS).getCruiseFactor(), 0.0);
        assertEquals(0.82, ServiceClassProfile.of(ServiceClass.FP).getCruiseFactor(), 0.0);
        assertEquals(0.78, ServiceClassProfile.of(ServiceClass.TT).getCruiseFactor(), 0.0);
        assertEquals(0.88, ServiceClassProfile.of(ServiceClass.SF).getCruiseFactor(), 0.0);
        assertEquals(25, ServiceClassProfile.of(ServiceClass.ORD).getDefaultDwellSec());
        assertEquals(45, ServiceClassProfile.of(ServiceClass.FSLS).getDefaultDwellSec());
        assertEquals(40, ServiceClassProfile.of(ServiceClass.LS).getDefaultDwellSec());
        assertEquals(90, ServiceClassProfile.of(ServiceClass.FP).getDefaultDwellSec());
        assertEquals(30, ServiceClassProfile.of(ServiceClass.TT).getDefaultDwellSec());
        assertEquals(120, ServiceClassProfile.of(ServiceClass.SF).getDefaultDwellSec());

        for (ServiceClass serviceClass : ServiceClass.values()) {
            LiveEtaProjection.Input input = baseInput(serviceClass, START);
            long[] baselineReach = input.initialExpectedReachMillis.clone();
            LiveEtaProjection.Result result = LiveEtaProjection.project(input);
            assertEquals(serviceClass.name(),
                    baselineReach[2], result.destinationArrivalMillis);
            assertEquals(serviceClass.name(),
                    EtaEstimateSource.SERVICE_CLASS_BASELINE, result.destinationSource);
            assertArrayEqualsLong(baselineReach, input.initialExpectedReachMillis);
        }
    }

    @Test
    public void fasterProgressMovesDestinationAndRemainingStopEtasEarlier() {
        LiveEtaProjection.Input input = baseInput(ServiceClass.LS, START + 400_000L);
        input.progressFraction = 0.5;
        input.distanceAlongRouteKm = 8.0;
        input.currentStopIndex = 0;

        LiveEtaProjection.Result result = LiveEtaProjection.project(input);

        assertEquals(START + 1_240_000L, result.destinationArrivalMillis);
        assertTrue(result.destinationArrivalMillis < BASE_REACH_2);
        assertEquals(EtaEstimateSource.LIVE_GPS_ADJUSTED, result.destinationSource);
        assertTrue(result.stops.get(1).liveReachMillis < BASE_REACH_1);
    }

    @Test
    public void earlyDepartureFromIntermediateStopMovesLaterEtasEarlier() {
        LiveEtaProjection.Input input = baseInput(ServiceClass.LS, START + 730_000L);
        input.progressFraction = 0.5;
        input.distanceAlongRouteKm = 8.0;
        input.currentStopIndex = 2;
        input.observedReachMillis[1] = START + 700_000L;
        input.observedLeaveMillis[1] = START + 720_000L;

        LiveEtaProjection.Result result = LiveEtaProjection.project(input);

        LiveEtaProjection.StopProjection stop1 = result.stops.get(1);
        assertEquals(START + 700_000L, stop1.liveReachMillis);
        assertEquals(START + 720_000L, stop1.liveLeaveMillis);
        assertTrue(stop1.hasObservedReach);
        assertTrue(stop1.hasObservedLeave);
        assertEquals(StopProgressStatus.PASSED, stop1.status);
        assertEquals(EtaEstimateSource.LIVE_GPS_ADJUSTED, stop1.source);
        assertEquals(START + 1_530_000L, result.destinationArrivalMillis);
        assertTrue(result.destinationArrivalMillis < BASE_REACH_2);
    }

    @Test
    public void delayedStopMovesPredictionsLaterFromActualDepartureAnchor() {
        LiveEtaProjection.Input input = baseInput(ServiceClass.LS, START + 1_270_000L);
        input.progressFraction = 0.5;
        input.distanceAlongRouteKm = 8.0;
        input.currentStopIndex = 2;
        input.observedReachMillis[1] = START + 1_200_000L;
        input.observedLeaveMillis[1] = START + 1_260_000L;

        LiveEtaProjection.Result result = LiveEtaProjection.project(input);

        LiveEtaProjection.StopProjection stop1 = result.stops.get(1);
        assertEquals(START + 1_200_000L, stop1.liveReachMillis);
        assertEquals(START + 1_260_000L, stop1.liveLeaveMillis);
        assertEquals(EtaEstimateSource.LIVE_GPS_ADJUSTED, stop1.source);
        long expectedAnchor = BASE_REACH_2 + (START + 1_270_000L - BASE_LEAVE_1);
        assertEquals(expectedAnchor, result.destinationArrivalMillis);
        assertTrue(result.destinationArrivalMillis > BASE_REACH_2);
        assertTrue(result.destinationArrivalMillis > START + 1_270_000L);
    }

    @Test
    public void reachedStopShowsActualReachAndProjectedLeaveWhileDwelling() {
        LiveEtaProjection.Input input = baseInput(ServiceClass.LS, START + 760_000L);
        input.progressFraction = 0.5;
        input.distanceAlongRouteKm = 8.0;
        input.currentStopIndex = 1;
        input.insideStop = true;
        input.observedReachMillis[1] = START + 700_000L;

        LiveEtaProjection.Result result = LiveEtaProjection.project(input);

        LiveEtaProjection.StopProjection stop1 = result.stops.get(1);
        assertEquals(StopProgressStatus.CURRENT, stop1.status);
        assertEquals(START + 700_000L, stop1.liveReachMillis);
        assertTrue(stop1.hasObservedReach);
        assertFalse(stop1.hasObservedLeave);
        assertEquals(START + 760_000L, stop1.liveLeaveMillis);
        assertTrue(stop1.liveReachMillis <= START + 760_000L);
        assertEquals(START + 1_560_000L, result.destinationArrivalMillis);
    }

    @Test
    public void passedStopWithoutRecordedReachShowsUnavailableInsteadOfFutureEta() {
        LiveEtaProjection.Input input = baseInput(ServiceClass.LS, START + 900_000L);
        input.progressFraction = 0.7;
        input.distanceAlongRouteKm = 11.2;
        input.currentStopIndex = 2;

        LiveEtaProjection.Result result = LiveEtaProjection.project(input);

        LiveEtaProjection.StopProjection passed = result.stops.get(1);
        assertEquals(StopProgressStatus.PASSED, passed.status);
        assertEquals(0L, passed.liveReachMillis);
        assertEquals(0L, passed.liveLeaveMillis);
        assertFalse(passed.hasObservedReach);
        assertEquals(EtaEstimateSource.UNAVAILABLE, passed.source);
        assertEquals(0.0, passed.confidence, 1e-9);
        assertEquals(BASE_REACH_1, passed.baselineReachMillis);
        assertEquals(BASE_LEAVE_1, passed.baselineLeaveMillis);
    }

    @Test
    public void insufficientSpeedSamplesAreIgnoredByProjection() {
        LiveEtaProjection.Input input = baseInput(ServiceClass.LS, START + 400_000L);
        input.progressFraction = 0.5;
        input.distanceAlongRouteKm = 8.0;
        input.currentStopIndex = 0;
        input.movementContextEligible = true;
        input.stableSpeedKmh = 120.0;
        input.stableSpeedSampleCount = LiveEtaProjection.MIN_SPEED_SAMPLES - 1;
        input.stableSpeedSpanMillis = 10_000L;

        LiveEtaProjection.Result result = LiveEtaProjection.project(input);

        assertEquals(0.0, result.speedWeight, 1e-9);
        assertEquals(START + 1_240_000L, result.destinationArrivalMillis);
        assertEquals(EtaEstimateSource.LIVE_GPS_ADJUSTED, result.destinationSource);
    }

    @Test
    public void destinationReachedAtActualTimeStaysActualNotStaleBaseline() {
        LiveEtaProjection.Input input = baseInput(ServiceClass.LS, START + 610_000L);
        input.progressFraction = 1.0;
        input.distanceAlongRouteKm = 16.0;
        input.currentStopIndex = 2;
        input.observedReachMillis[2] = START + 600_000L;
        input.observedLeaveMillis[2] = START + 600_000L;

        LiveEtaProjection.Result result = LiveEtaProjection.project(input);

        LiveEtaProjection.StopProjection destination = result.stops.get(2);
        assertEquals(START + 600_000L, destination.liveReachMillis);
        assertEquals(START + 600_000L, destination.liveLeaveMillis);
        assertTrue(destination.hasObservedReach);
        assertTrue(destination.hasObservedLeave);
        assertEquals(EtaEstimateSource.LIVE_GPS_ADJUSTED, destination.source);
        assertEquals(START + 600_000L, result.destinationArrivalMillis);
        assertTrue(result.destinationArrivalMillis != BASE_REACH_2);
        assertEquals(BASE_REACH_2, destination.baselineReachMillis);
    }

    @Test
    public void threeOrMoreValidMatchingHistoricalTripsShiftPriorWithoutBaselineChanges() {
        List<EtaPredictionEngine.HistoricalStopSample> history = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            EtaPredictionEngine.HistoricalStopSample valid =
                    HistoricalObservationValidator.toSample(
                            "stop_2",
                            START,
                            START + 4_000_000L,
                            START + 1_900_000L,
                            START + 1_900_000L,
                            ServiceClass.LS,
                            DAY_OF_WEEK,
                            DEPARTURE_MINUTE,
                            false,
                            false);
            assertNotNull(valid);
            history.add(valid);
        }
        // Mismatched observations are ignored by matching rules.
        history.add(new EtaPredictionEngine.HistoricalStopSample(
                "stop_2", 1000L, 0L, ServiceClass.LS, 7, DEPARTURE_MINUTE)); // weekend
        history.add(new EtaPredictionEngine.HistoricalStopSample(
                "stop_2", 1000L, 0L, ServiceClass.ORD, DAY_OF_WEEK, DEPARTURE_MINUTE));
        history.add(new EtaPredictionEngine.HistoricalStopSample(
                "stop_2", 1000L, 0L, ServiceClass.LS, DAY_OF_WEEK, 900)); // outside window
        history.add(new EtaPredictionEngine.HistoricalStopSample(
                "other_stop", 1000L, 0L, ServiceClass.LS, DAY_OF_WEEK, DEPARTURE_MINUTE));

        LiveEtaProjection.Input input = baseInput(ServiceClass.LS, START);
        input.historicalSamples = history;

        LiveEtaProjection.Result result = LiveEtaProjection.project(input);

        assertEquals(START + 1_900_000L, result.destinationArrivalMillis);
        assertEquals(EtaEstimateSource.HISTORICAL_PATTERN, result.destinationSource);
        assertEquals(BASE_REACH_2, result.stops.get(2).baselineReachMillis);
        assertArrayEqualsLong(
                new long[]{START, BASE_REACH_1, BASE_REACH_2},
                input.initialExpectedReachMillis);
    }

    @Test
    public void fewerThanThreeValidTripsOrInvalidObservationsKeepBaselinePrior() {
        List<EtaPredictionEngine.HistoricalStopSample> history = new ArrayList<>();
        history.add(new EtaPredictionEngine.HistoricalStopSample(
                "stop_2", 1900L, 0L, ServiceClass.LS, DAY_OF_WEEK, DEPARTURE_MINUTE));
        history.add(new EtaPredictionEngine.HistoricalStopSample(
                "stop_2", 1900L, 0L, ServiceClass.LS, DAY_OF_WEEK, DEPARTURE_MINUTE));

        assertNull(HistoricalObservationValidator.toSample(
                "stop_2", START, START + 4_000_000L, START + 1_900_000L,
                START + 1_900_000L, ServiceClass.LS, DAY_OF_WEEK, DEPARTURE_MINUTE,
                true, false));
        assertNull(HistoricalObservationValidator.toSample(
                "stop_2", START, START + 4_000_000L, START + 1_900_000L,
                START + 1_900_000L, ServiceClass.LS, DAY_OF_WEEK, DEPARTURE_MINUTE,
                false, true));
        assertNull(HistoricalObservationValidator.toSample(
                "stop_2", START, START + 4_000_000L, START + 5_000_000L,
                START + 5_000_000L, ServiceClass.LS, DAY_OF_WEEK, DEPARTURE_MINUTE,
                false, false));

        LiveEtaProjection.Input input = baseInput(ServiceClass.LS, START);
        input.historicalSamples = history;

        LiveEtaProjection.Result result = LiveEtaProjection.project(input);

        assertEquals(BASE_REACH_2, result.destinationArrivalMillis);
        assertEquals(EtaEstimateSource.SERVICE_CLASS_BASELINE, result.destinationSource);
    }

    @Test
    public void lowQualityOrPausedStateUsesConservativePriorAndSlidesLaterDuringHalt() {
        List<EtaPredictionEngine.HistoricalStopSample> history = Arrays.asList(
                new EtaPredictionEngine.HistoricalStopSample(
                        "stop_2", 2300L, 0L, ServiceClass.LS, DAY_OF_WEEK, DEPARTURE_MINUTE),
                new EtaPredictionEngine.HistoricalStopSample(
                        "stop_2", 2300L, 0L, ServiceClass.LS, DAY_OF_WEEK, DEPARTURE_MINUTE),
                new EtaPredictionEngine.HistoricalStopSample(
                        "stop_2", 2300L, 0L, ServiceClass.LS, DAY_OF_WEEK, DEPARTURE_MINUTE));

        LiveEtaProjection.Input early = baseInput(ServiceClass.LS, START + 400_000L);
        early.progressFraction = 0.5;
        early.distanceAlongRouteKm = 8.0;
        early.lowQuality = true;
        early.movementContextEligible = true;
        early.stableSpeedKmh = 120.0;
        early.stableSpeedSampleCount = 10;
        early.stableSpeedSpanMillis = 20_000L;
        early.historicalSamples = history;

        LiveEtaProjection.Result earlyResult = LiveEtaProjection.project(early);
        assertEquals(START + 1_240_000L, earlyResult.destinationArrivalMillis);
        assertEquals(EtaEstimateSource.SERVICE_CLASS_BASELINE, earlyResult.destinationSource);
        assertEquals(LiveEtaProjection.LOW_QUALITY_CONFIDENCE,
                earlyResult.destinationConfidence, 1e-9);
        assertEquals(0.0, earlyResult.speedWeight, 1e-9);
        assertTrue(Double.isNaN(earlyResult.effectiveSpeedKmh));

        LiveEtaProjection.Input halted = baseInput(ServiceClass.LS, START + 1_000_000L);
        halted.progressFraction = 0.5;
        halted.distanceAlongRouteKm = 8.0;
        halted.lowQuality = true;
        halted.movementContextEligible = true;
        halted.stableSpeedKmh = 120.0;
        halted.stableSpeedSampleCount = 10;
        halted.stableSpeedSpanMillis = 20_000L;
        halted.historicalSamples = history;

        LiveEtaProjection.Result haltedResult = LiveEtaProjection.project(halted);
        assertEquals(START + 1_840_000L, haltedResult.destinationArrivalMillis);
        assertTrue(haltedResult.destinationArrivalMillis
                > earlyResult.destinationArrivalMillis);

        LiveEtaProjection.Input paused = baseInput(ServiceClass.LS, START + 400_000L);
        paused.progressFraction = 0.5;
        paused.distanceAlongRouteKm = 8.0;
        paused.paused = true;
        paused.movementContextEligible = true;
        paused.stableSpeedKmh = 120.0;
        paused.stableSpeedSampleCount = 10;
        paused.stableSpeedSpanMillis = 20_000L;
        paused.historicalSamples = history;

        LiveEtaProjection.Result pausedResult = LiveEtaProjection.project(paused);
        assertEquals(START + 1_240_000L, pausedResult.destinationArrivalMillis);
        assertEquals(EtaEstimateSource.SERVICE_CLASS_BASELINE, pausedResult.destinationSource);
        assertEquals(LiveEtaProjection.LOW_QUALITY_CONFIDENCE,
                pausedResult.destinationConfidence, 1e-9);
        assertEquals(0.0, pausedResult.speedWeight, 1e-9);
    }

    @Test
    public void longHaltAtStopDoesNotCountAsFasterProgress() {
        LiveEtaProjection.Input stopHalt = baseInput(ServiceClass.LS, START + 1_200_000L);
        stopHalt.progressFraction = 0.5;
        stopHalt.distanceAlongRouteKm = 8.0;
        stopHalt.currentStopIndex = 1;
        stopHalt.insideStop = true;
        stopHalt.observedReachMillis[1] = START + 700_000L;

        LiveEtaProjection.Result result = LiveEtaProjection.project(stopHalt);

        assertEquals(EtaEstimateSource.LIVE_GPS_ADJUSTED,
                result.stops.get(1).source);
        assertEquals(START + 700_000L, result.stops.get(1).liveReachMillis);
        assertEquals(START + 1_200_000L, result.stops.get(1).liveLeaveMillis);
        assertEquals(START + 2_000_000L, result.destinationArrivalMillis);
        assertTrue(result.destinationArrivalMillis > BASE_REACH_2);
    }

    @Test
    public void speedEvidenceMovesEtaEarlierWithinDeclaredBoundsAndOutlierStateIsClamped() {
        long nowMillis = START + 400_000L;
        StableSpeedEstimator estimator = new StableSpeedEstimator();
        estimator.record(nowMillis - 4_000L, 55.0, true);
        estimator.record(nowMillis - 2_000L, 55.0, true);
        estimator.record(nowMillis, 130.0, true);

        LiveEtaProjection.Input fast = baseInput(ServiceClass.LS, nowMillis);
        fast.progressFraction = 0.5;
        fast.distanceAlongRouteKm = 8.0;
        fast.movementContextEligible = true;
        fast.setSpeedEvidence(estimator.snapshot(nowMillis));

        LiveEtaProjection.Result fastResult = LiveEtaProjection.project(fast);
        assertEquals(55.0, fastResult.effectiveSpeedKmh, 1e-9);
        assertTrue(fastResult.speedWeight > 0.0);
        assertTrue(fastResult.destinationArrivalMillis < BASE_REACH_2);
        assertTrue(fastResult.destinationArrivalMillis > START + 400_000L);

        LiveEtaProjection.Input extremelyFast = baseInput(ServiceClass.LS, START + 400_000L);
        extremelyFast.progressFraction = 0.5;
        extremelyFast.distanceAlongRouteKm = 8.0;
        extremelyFast.movementContextEligible = true;
        extremelyFast.stableSpeedKmh = 140.0;
        extremelyFast.stableSpeedSampleCount = 10;
        extremelyFast.stableSpeedSpanMillis = 20_000L;

        LiveEtaProjection.Result fastClamped = LiveEtaProjection.project(extremelyFast);
        long expectedMinRunning = Math.round(800_000L * LiveEtaProjection.MIN_TIME_MULTIPLIER);
        assertEquals(START + 400_000L + expectedMinRunning + 40_000L,
                fastClamped.destinationArrivalMillis);

        LiveEtaProjection.Input extremelySlow = baseInput(ServiceClass.LS, START + 400_000L);
        extremelySlow.progressFraction = 0.5;
        extremelySlow.distanceAlongRouteKm = 8.0;
        extremelySlow.movementContextEligible = true;
        extremelySlow.stableSpeedKmh = 5.0;
        extremelySlow.stableSpeedSampleCount = 10;
        extremelySlow.stableSpeedSpanMillis = 20_000L;

        LiveEtaProjection.Result slowClamped = LiveEtaProjection.project(extremelySlow);
        long expectedMaxRunning = Math.round(800_000L * LiveEtaProjection.MAX_TIME_MULTIPLIER);
        assertEquals(START + 400_000L + expectedMaxRunning + 40_000L,
                slowClamped.destinationArrivalMillis);
    }

    @Test
    public void finalShortSegmentUsesRemainingProgressInsteadOfStaleDelayOffset() {
        LiveEtaProjection.Input input = baseInput(ServiceClass.LS, START + 1_330_000L);
        input.progressFraction = 0.95;
        input.distanceAlongRouteKm = 15.2;
        input.currentStopIndex = 2;
        input.observedReachMillis[1] = START + 1_300_000L;
        input.observedLeaveMillis[1] = START + 1_320_000L;

        LiveEtaProjection.Result result = LiveEtaProjection.project(input);

        assertEquals(START + 1_410_000L, result.destinationArrivalMillis);
        long staleLateBaseline = BASE_REACH_2 + (START + 1_320_000L - BASE_LEAVE_1);
        assertTrue(result.destinationArrivalMillis < staleLateBaseline);
        assertTrue(result.destinationArrivalMillis - (START + 1_330_000L) < 120_000L);
        assertEquals(START + 1_320_000L, result.stops.get(1).liveLeaveMillis);
    }

    private static LiveEtaProjection.Input baseInput(ServiceClass serviceClass, long nowMillis) {
        ServiceClassProfile profile = ServiceClassProfile.of(serviceClass);
        int dwell = profile.expectedDwellSec(StopType.MAJOR_HUB, true, 0);
        List<EtaPredictionEngine.RouteStopInput> routeInputs = Arrays.asList(
                new EtaPredictionEngine.RouteStopInput(
                        "stop_0", StopType.STAND, true, dwell, 0L),
                new EtaPredictionEngine.RouteStopInput(
                        "stop_1", StopType.MAJOR_HUB, true, dwell, 600L),
                new EtaPredictionEngine.RouteStopInput(
                        "stop_2", StopType.STAND, true, dwell, 1200L));
        List<EtaPredictionEngine.StopEtaPrediction> baseline = EtaPredictionEngine.predict(
                START,
                serviceClass,
                DAY_OF_WEEK,
                DEPARTURE_MINUTE,
                routeInputs,
                Collections.emptyList(),
                0L);

        LiveEtaProjection.Input input = new LiveEtaProjection.Input();
        input.nowMillis = nowMillis;
        input.baselineReferenceMillis = START;
        input.serviceClass = serviceClass;
        input.dayOfWeek = DAY_OF_WEEK;
        input.departureMinuteOfDay = DEPARTURE_MINUTE;
        input.stops = Arrays.asList(
                new LiveEtaProjection.StopSpec(
                        0, "stop_0", StopType.STAND, true, dwell, 0L, 0.0),
                new LiveEtaProjection.StopSpec(
                        1, "stop_1", StopType.MAJOR_HUB, true, dwell, 600L, 8.0),
                new LiveEtaProjection.StopSpec(
                        2, "stop_2", StopType.STAND, true, dwell, 1200L, 16.0));
        input.initialExpectedReachMillis = new long[]{
                baseline.get(0).baselineReachMillis,
                baseline.get(1).baselineReachMillis,
                baseline.get(2).baselineReachMillis};
        input.initialExpectedLeaveMillis = new long[]{
                baseline.get(0).baselineLeaveMillis,
                baseline.get(1).baselineLeaveMillis,
                baseline.get(2).baselineLeaveMillis};
        input.observedReachMillis = new long[3];
        input.observedLeaveMillis = new long[3];
        input.passageInferred = new boolean[3];
        input.currentStopIndex = 0;
        input.routeLengthMeters = 16_000.0;
        return input;
    }

    private static void assertArrayEqualsLong(long[] expected, long[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals("index " + i, expected[i], actual[i]);
        }
    }
}
