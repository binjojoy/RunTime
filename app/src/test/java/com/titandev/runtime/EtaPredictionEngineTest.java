package com.titandev.runtime;

import com.titandev.runtime.domain.EtaPredictionEngine;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;
import com.titandev.runtime.domain.StopType;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EtaPredictionEngineTest {

    private final List<EtaPredictionEngine.RouteStopInput> stops = Arrays.asList(
            new EtaPredictionEngine.RouteStopInput("stop_0", StopType.STAND, true, 0, 0L),
            new EtaPredictionEngine.RouteStopInput("stop_1", StopType.MAJOR_HUB, true, 40, 600L),
            new EtaPredictionEngine.RouteStopInput("stop_2", StopType.STAND, true, 0, 1200L)
    );

    @Test
    public void serviceClassFactorsRemainUnchangedAndOrdScalesRawDrivingBaseline() {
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

        // 34.11-minute raw OSRM driving baseline = 2047 s; ORD running time is ~55 minutes.
        long rawDrivingBaselineSec = Math.round(34.11 * 60.0);
        long ordRunningSec = ServiceClassProfile.of(ServiceClass.ORD)
                .computeRunningDurationSec(rawDrivingBaselineSec);
        assertEquals(3302L, ordRunningSec);
        assertTrue(ordRunningSec / 60.0 > 54.0 && ordRunningSec / 60.0 < 56.0);
    }

    @Test
    public void perStopBaselineIncludesRunningAndIntermediateDwell() {
        long startMillis = 1_700_000_000_000L;
        List<EtaPredictionEngine.StopEtaPrediction> result = EtaPredictionEngine.predict(
                startMillis, ServiceClass.LS, 2, 510, stops, Collections.emptyList(), 0L);

        EtaPredictionEngine.StopEtaPrediction origin = result.get(0);
        EtaPredictionEngine.StopEtaPrediction middle = result.get(1);
        EtaPredictionEngine.StopEtaPrediction destination = result.get(2);

        assertEquals(startMillis, origin.baselineReachMillis);
        assertEquals(startMillis, origin.baselineLeaveMillis);
        assertEquals(startMillis + 800_000L, middle.baselineReachMillis);
        assertEquals(startMillis + 840_000L, middle.baselineLeaveMillis);
        assertEquals(startMillis + 1_640_000L, destination.baselineReachMillis);
        assertEquals(destination.baselineReachMillis, destination.baselineLeaveMillis);
        assertTrue(origin.baselineReachMillis < middle.baselineReachMillis
                && middle.baselineLeaveMillis < destination.baselineReachMillis);
    }

    @Test
    public void routeEstimateMatchesPerStopDestinationBaseline() {
        long startMillis = 1_700_000_000_000L;
        List<EtaPredictionEngine.StopEtaPrediction> predictions = EtaPredictionEngine.predict(
                startMillis, ServiceClass.LS, 2, 510, stops, Collections.emptyList(), 0L);
        long expectedTotalSec = (predictions.get(2).baselineReachMillis - startMillis) / 1000L;

        assertEquals(expectedTotalSec,
                EtaPredictionEngine.estimateTotalBaselineDurationSec(ServiceClass.LS, stops));
        assertEquals(1_640L, EtaPredictionEngine.estimateTotalBaselineDurationSec(
                ServiceClass.LS, stops));
        assertEquals(0L, EtaPredictionEngine.estimateTotalBaselineDurationSec(
                ServiceClass.LS, Collections.singletonList(stops.get(0))));
    }

    @Test
    public void tooFewMatchingHistoricalTripsKeepsServiceClassBaseline() {
        long startMillis = 1_700_000_000_000L;
        List<EtaPredictionEngine.HistoricalStopSample> history = Arrays.asList(
                new EtaPredictionEngine.HistoricalStopSample("stop_2", 1500L, 0L, ServiceClass.LS, 1, 500),
                new EtaPredictionEngine.HistoricalStopSample("stop_2", 1800L, 0L, ServiceClass.LS, 3, 520),
                // Different service class and weekend sample must not count toward weekday history.
                new EtaPredictionEngine.HistoricalStopSample("stop_2", 900L, 0L, ServiceClass.ORD, 2, 510),
                new EtaPredictionEngine.HistoricalStopSample("stop_2", 950L, 0L, ServiceClass.LS, 7, 510));

        EtaPredictionEngine.StopEtaPrediction destination = EtaPredictionEngine.predict(
                startMillis, ServiceClass.LS, 2, 510, stops, history, 0L).get(2);

        assertFalse(destination.hasHistoricalData);
        assertEquals(2, destination.historicalSampleCount);
        assertEquals(destination.baselineReachMillis, destination.avgReachMillis);
        assertEquals(destination.baselineReachMillis, destination.bestReachMillis);
        assertEquals(destination.baselineReachMillis, destination.worstReachMillis);
    }

    @Test
    public void liveDelayAndHistoryDoNotRewriteBaseline() {
        long startMillis = 1_700_000_000_000L;
        long coldBaseline = EtaPredictionEngine.predict(
                startMillis, ServiceClass.LS, 2, 510, stops, Collections.emptyList(), 0L)
                .get(2).baselineReachMillis;
        long coldBaselineLeave = EtaPredictionEngine.predict(
                startMillis, ServiceClass.LS, 2, 510, stops, Collections.emptyList(), 0L)
                .get(2).baselineLeaveMillis;
        List<EtaPredictionEngine.HistoricalStopSample> history = Arrays.asList(
                new EtaPredictionEngine.HistoricalStopSample("stop_2", 1500L, 0L, ServiceClass.LS, 1, 500),
                new EtaPredictionEngine.HistoricalStopSample("stop_2", 1800L, 0L, ServiceClass.LS, 3, 520),
                new EtaPredictionEngine.HistoricalStopSample("stop_2", 2100L, 0L, ServiceClass.LS, 4, 530));

        EtaPredictionEngine.StopEtaPrediction predicted = EtaPredictionEngine.predict(
                startMillis, ServiceClass.LS, 2, 510, stops, history, 120L).get(2);

        assertEquals(coldBaseline, predicted.baselineReachMillis);
        assertEquals(coldBaselineLeave, predicted.baselineLeaveMillis);
        assertTrue(predicted.hasHistoricalData);
        assertEquals(3, predicted.historicalSampleCount);
    }

    @Test
    public void coldStart_zeroTrips_usesMapBaseline() {
        long startMillis = 1_700_000_000_000L;
        List<EtaPredictionEngine.StopEtaPrediction> result = EtaPredictionEngine.predict(
                startMillis,
                ServiceClass.LS,
                2, // Tuesday
                510, // 08:30
                stops,
                Collections.emptyList(),
                0L);

        assertEquals(3, result.size());
        EtaPredictionEngine.StopEtaPrediction dest = result.get(2);
        assertFalse(dest.hasHistoricalData);
        assertEquals(dest.baselineReachMillis, dest.avgReachMillis);
        assertEquals(dest.bestReachMillis, dest.worstReachMillis);
    }

    @Test
    public void historicalTrips_atLeast3_computesPercentilesAndLiveDelayShift() {
        long startMillis = 1_700_000_000_000L;
        List<EtaPredictionEngine.HistoricalStopSample> history = Arrays.asList(
                new EtaPredictionEngine.HistoricalStopSample("stop_2", 1500L, 0L, ServiceClass.LS, 1, 500),
                new EtaPredictionEngine.HistoricalStopSample("stop_2", 1800L, 0L, ServiceClass.LS, 3, 520),
                new EtaPredictionEngine.HistoricalStopSample("stop_2", 2100L, 0L, ServiceClass.LS, 4, 530),
                new EtaPredictionEngine.HistoricalStopSample("stop_2", 2400L, 0L, ServiceClass.LS, 5, 540),
                // Weekend sample should be excluded for weekday query
                new EtaPredictionEngine.HistoricalStopSample("stop_2", 900L, 0L, ServiceClass.LS, 7, 510)
        );

        long liveDelaySec = 120L; // +2 min
        List<EtaPredictionEngine.StopEtaPrediction> result = EtaPredictionEngine.predict(
                startMillis,
                ServiceClass.LS,
                2, // Tuesday (weekday)
                510,
                stops,
                history,
                liveDelaySec);

        EtaPredictionEngine.StopEtaPrediction dest = result.get(2);
        assertTrue(dest.hasHistoricalData);
        assertEquals(4, dest.historicalSampleCount);
        assertTrue(dest.bestReachMillis < dest.avgReachMillis);
        assertTrue(dest.avgReachMillis < dest.worstReachMillis);

        // Compare with 0 live delay to verify exact +120s shift
        List<EtaPredictionEngine.StopEtaPrediction> noDelay = EtaPredictionEngine.predict(
                startMillis, ServiceClass.LS, 2, 510, stops, history, 0L);
        assertEquals(
                noDelay.get(2).avgReachMillis + liveDelaySec * 1000L,
                dest.avgReachMillis);
    }
}
