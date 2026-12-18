package com.titandev.runtime;

import com.titandev.runtime.domain.EtaPredictionEngine;
import com.titandev.runtime.domain.ServiceClass;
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
