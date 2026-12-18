package com.titandev.runtime;

import com.titandev.runtime.domain.TrafficAndHaltAnalyzer;
import com.titandev.runtime.domain.TripState;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TrafficAndHaltAnalyzerTest {

    @Test
    public void excessDwellPastExpectedPlus15s_reclassifiesToTrafficBlock() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);

        // Expected dwell 25s + 15s grace = 40s allowed boarding dwell
        TrafficAndHaltAnalyzer.AnalysisSnapshot s1 = analyzer.onTick(30L, 0.5, 20.0, 25, false, false);
        assertEquals(TripState.BOARDING_DWELL, s1.state);
        assertEquals(30L, s1.totalStopDwellSec);
        assertEquals(0L, s1.totalTrafficDelaySec);

        // Next 20s -> 10s goes to dwell (reaching 40s), 10s goes to traffic delay
        TrafficAndHaltAnalyzer.AnalysisSnapshot s2 = analyzer.onTick(20L, 0.2, 20.0, 25, false, false);
        assertEquals(TripState.TRAFFIC_BLOCK, s2.state);
        assertEquals(40L, s2.totalStopDwellSec);
        assertEquals(10L, s2.totalTrafficDelaySec);
    }

    @Test
    public void stationaryOutsideStop_triggersWarningAtThreshold() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);

        TrafficAndHaltAnalyzer.AnalysisSnapshot s1 = analyzer.onTick(100L, 0.0, 300.0, 0, false, false);
        assertEquals(TripState.TRAFFIC_BLOCK, s1.state);
        assertFalse(s1.stationaryWarningActive);

        TrafficAndHaltAnalyzer.AnalysisSnapshot s2 = analyzer.onTick(80L, 0.0, 300.0, 0, false, false);
        assertEquals(TripState.TRAFFIC_BLOCK, s2.state);
        assertTrue(s2.stationaryWarningActive);
    }

    @Test
    public void twoStageArrival_confirmsAfter15sStationaryOrVehicleExit() {
        TrafficAndHaltAnalyzer dwellArrival = new TrafficAndHaltAnalyzer(80.0, 180L);
        TrafficAndHaltAnalyzer.AnalysisSnapshot before = dwellArrival.onTick(10L, 1.0, 40.0, 30, true, false);
        assertEquals(TripState.BOARDING_DWELL, before.state);

        TrafficAndHaltAnalyzer.AnalysisSnapshot confirmed = dwellArrival.onTick(5L, 0.5, 40.0, 30, true, false);
        assertEquals(TripState.ARRIVED, confirmed.state);

        TrafficAndHaltAnalyzer exitArrival = new TrafficAndHaltAnalyzer(80.0, 180L);
        TrafficAndHaltAnalyzer.AnalysisSnapshot exited = exitArrival.onTick(2L, 4.0, 50.0, 30, true, true);
        assertEquals(TripState.ARRIVED, exited.state);
    }
}
