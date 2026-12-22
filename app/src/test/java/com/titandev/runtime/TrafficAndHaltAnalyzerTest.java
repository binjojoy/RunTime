package com.titandev.runtime;

import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.TrafficAndHaltAnalyzer;
import com.titandev.runtime.domain.TrafficEvidence;
import com.titandev.runtime.domain.TripState;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Rewritten expectations for the time-aware motion/halt classifier.
 *
 * <p>Rules under test: brief stationary pauses are not traffic or halts; prolonged halts
 * outside stop dwell become UNEXPECTED_HALT; excess stop dwell is not silently relabelled as
 * traffic; confirmed traffic requires trustworthy external evidence; sustained slow movement
 * outside approach is a congestion estimate only; destination arrival requires sustained
 * stationary evidence plus vehicle-exit or user confirmation.</p>
 */
public class TrafficAndHaltAnalyzerTest {

    private TrafficAndHaltAnalyzer.AnalysisSnapshot tickContext(
            TrafficAndHaltAnalyzer analyzer,
            long deltaSec,
            double speedKmh,
            double distToNearestStopM,
            int expectedStopDwellSec,
            boolean isDestinationStop,
            boolean insideStop,
            boolean approachingStop,
            boolean vehicleExitConfirmed,
            TrafficEvidence evidence) {
        return analyzer.tick(new TrafficAndHaltAnalyzer.TickContext(
                deltaSec, speedKmh, distToNearestStopM, expectedStopDwellSec,
                isDestinationStop, insideStop, approachingStop, vehicleExitConfirmed,
                evidence));
    }

    @Test
    public void movingTick_estimatesMovingState() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        TrafficAndHaltAnalyzer.AnalysisSnapshot s = analyzer.onTick(10L, 20.0, 500.0, 0, false, false);
        assertEquals(TripState.MOVING, s.state);
        assertEquals(10L, s.totalMovingSec);
        assertFalse(s.stationaryWarningActive);
    }

    @Test
    public void briefStationaryPause_isIgnored() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        // Establish movement.
        TrafficAndHaltAnalyzer.AnalysisSnapshot moving = analyzer.onTick(10L, 20.0, 500.0, 0, false, false);
        assertEquals(TripState.MOVING, moving.state);

        // A 5s stationary pause (below SHORT_PAUSE_SEC) must not create a halt.
        TrafficAndHaltAnalyzer.AnalysisSnapshot s = analyzer.onTick(5L, 0.0, 500.0, 0, false, false);
        assertEquals(TripState.MOVING, s.state);
        assertEquals(0L, s.totalUnexpectedHaltSec);
        assertEquals(0L, s.totalTrafficDelaySec);
        assertFalse(s.stationaryWarningActive);
    }

    @Test
    public void longStationaryOutsideStop_isUnexpectedHalt() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        analyzer.onTick(10L, 20.0, 500.0, 0, false, false);

        // 5s pause below SHORT_PAUSE_SEC (8s) is ignored.
        TrafficAndHaltAnalyzer.AnalysisSnapshot s1 = analyzer.onTick(5L, 0.0, 500.0, 0, false, false);
        assertEquals(TripState.MOVING, s1.state);
        assertEquals(0L, s1.totalUnexpectedHaltSec);
        assertEquals(0L, s1.totalTrafficDelaySec);

        // The pause reaches 10s > SHORT_PAUSE_SEC; only the time beyond the
        // brief-pause threshold is billed as an unexpected halt.
        TrafficAndHaltAnalyzer.AnalysisSnapshot s2 = analyzer.onTick(5L, 0.0, 500.0, 0, false, false);
        assertEquals(TripState.UNEXPECTED_HALT, s2.state);
        assertEquals(2L, s2.totalUnexpectedHaltSec);
        assertEquals(0L, s2.totalTrafficDelaySec);
    }

    @Test
    public void stationaryAtStopWithinExpectedDwell_isBoardingDwell() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        // Inside the stop radius, expected dwell 25s, grace 15s -> allowed 40s.
        TrafficAndHaltAnalyzer.AnalysisSnapshot s = analyzer.onTick(30L, 0.5, 20.0, 25, false, false);
        assertEquals(TripState.BOARDING_DWELL, s.state);
        assertEquals(30L, s.totalStopDwellSec);
        assertEquals(HaltReason.BOARDING_DWELL, s.activeHaltReason);
    }

    @Test
    public void excessStopDwellBeyondExpectedPlusGrace_isUnexpectedHaltWithoutEvidence() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        // 30s dwell (within allowed 40s).
        TrafficAndHaltAnalyzer.AnalysisSnapshot s1 = analyzer.onTick(30L, 0.5, 20.0, 25, false, false);
        assertEquals(TripState.BOARDING_DWELL, s1.state);
        // Next 20s -> 10s goes to dwell (reaching 40s), 10s excess -> unexpected halt.
        TrafficAndHaltAnalyzer.AnalysisSnapshot s2 = analyzer.onTick(20L, 0.2, 20.0, 25, false, false);
        assertEquals(TripState.UNEXPECTED_HALT, s2.state);
        assertEquals(40L, s2.totalStopDwellSec);
        assertEquals(10L, s2.totalUnexpectedHaltSec);
        assertEquals(0L, s2.totalTrafficDelaySec);
    }

    @Test
    public void stationaryOutsideStopWithTrustworthyEvidence_isTrafficBlock() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        TrafficAndHaltAnalyzer.AnalysisSnapshot s = tickContext(
                analyzer, 10L, 0.0, 500.0, 0, false, false, false, false,
                TrafficEvidence.confirmedExternal("live_traffic_feed", 0L));
        assertEquals(TripState.TRAFFIC_BLOCK, s.state);
        assertEquals(10L, s.totalTrafficDelaySec);
        assertEquals(HaltReason.TRAFFIC_BLOCK, s.activeHaltReason);
    }

    @Test
    public void slowMovementOutsideApproach_isCongestionEstimateOnly() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        // Establish movement.
        analyzer.onTick(10L, 20.0, 500.0, 0, false, false);
        // 5s of slow movement (5 km/h, between stationary threshold 3 and creeping max 12),
        // far from any stop (not approaching).
        TrafficAndHaltAnalyzer.AnalysisSnapshot s = analyzer.onTick(5L, 5.0, 500.0, 0, false, false);
        // Below SLOW_CONGESTION_CONFIRM_SEC (15s) so still MOVING.
        assertEquals(TripState.MOVING, s.state);
        TrafficAndHaltAnalyzer.AnalysisSnapshot s2 = analyzer.onTick(10L, 5.0, 500.0, 0, false, false);
        assertEquals(TripState.CREEPING_CONGESTION, s2.state);
        assertEquals(10L, s2.totalSlowCongestionSec);
        assertEquals(0L, s2.totalTrafficDelaySec);
    }

    @Test
    public void destinationStationaryFor30s_entersArrivalPending_thenUserConfirmCompletes() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        // Inside destination stop, stationary.
        TrafficAndHaltAnalyzer.AnalysisSnapshot s1 = tickContext(
                analyzer, 10L, 1.0, 40.0, 0, true, true, true, false, TrafficEvidence.NONE);
        // Continue stationary until 30s accumulated.
        TrafficAndHaltAnalyzer.AnalysisSnapshot s2 = tickContext(
                analyzer, 25L, 1.0, 40.0, 0, true, true, true, false, TrafficEvidence.NONE);
        assertTrue(s2.arrivalPending);
        assertEquals(TripState.ARRIVAL_PENDING, s2.state);
        // User confirmation completes the trip.
        TrafficAndHaltAnalyzer.AnalysisSnapshot confirmed = analyzer.confirmArrivalByUser();
        assertEquals(TripState.ARRIVED, confirmed.state);
    }

    @Test
    public void vehicleExitAtDestinationRequiresSustainedStationaryFirst() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        // 10s stationary at the destination with vehicle exit already reported:
        // not enough sustained evidence yet.
        TrafficAndHaltAnalyzer.AnalysisSnapshot s1 = tickContext(
                analyzer, 10L, 1.0, 40.0, 0, true, true, true, true, TrafficEvidence.NONE);
        assertEquals(TripState.APPROACHING_STOP, s1.state);
        assertFalse(s1.arrivalPending);
        // 20 more seconds -> 30s total, still inside the destination with exit confirmed.
        TrafficAndHaltAnalyzer.AnalysisSnapshot s2 = tickContext(
                analyzer, 20L, 1.0, 40.0, 0, true, true, true, true, TrafficEvidence.NONE);
        assertEquals(TripState.ARRIVED, s2.state);
        assertFalse(s2.arrivalPending);
    }

    @Test
    public void confirmBeforeSustainedArrivalDoesNotComplete() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        TrafficAndHaltAnalyzer.AnalysisSnapshot s = tickContext(
                analyzer, 10L, 1.0, 40.0, 0, true, true, false, false, TrafficEvidence.NONE);
        TrafficAndHaltAnalyzer.AnalysisSnapshot confirmed = analyzer.confirmArrivalByUser();
        assertEquals(TripState.APPROACHING_STOP, confirmed.state);
        assertFalse(confirmed.arrivalPending);
    }

    @Test
    public void analyzerStartsWaitingWithNoTimersBeforeMovement() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        TrafficAndHaltAnalyzer.AnalysisSnapshot s = analyzer.snapshot();
        assertEquals(TripState.WAITING, s.state);
        assertEquals(0L, s.totalMovingSec);
        assertEquals(0L, s.totalStopDwellSec);
        assertEquals(0L, s.totalTrafficDelaySec);
        assertEquals(0L, s.totalUnexpectedHaltSec);
        assertEquals(0L, s.totalSlowCongestionSec);
        assertEquals(0L, s.currentHaltDurationSec);
        assertEquals(0L, s.activeElapsedSec());
        assertFalse(s.stationaryWarningActive);
        assertFalse(s.arrivalPending);
    }

    @Test
    public void trustworthyTrafficEvidenceRequiresRealExternalSource() {
        assertFalse(TrafficEvidence.NONE.isTrustworthy());
        TrafficEvidence blank = TrafficEvidence.confirmedExternal("   ", 0L);
        assertFalse(blank.isTrustworthy());
        assertEquals(TrafficEvidence.Source.NONE, blank.source);
        TrafficEvidence real = TrafficEvidence.confirmedExternal(" live_traffic_feed ", 123L);
        assertTrue(real.isTrustworthy());
        assertEquals("live_traffic_feed", real.sourceLabel);
    }

    @Test
    public void stationaryOutsideStopWithUntrustedEvidence_isUnexpectedHaltNotTraffic() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        analyzer.onTick(10L, 20.0, 500.0, 0, false, false);
        TrafficEvidence blank = TrafficEvidence.confirmedExternal("", 0L);
        TrafficAndHaltAnalyzer.AnalysisSnapshot s1 = tickContext(
                analyzer, 5L, 0.0, 500.0, 0, false, false, false, false, blank);
        assertEquals(TripState.MOVING, s1.state);
        assertEquals(0L, s1.totalUnexpectedHaltSec);
        assertEquals(0L, s1.totalTrafficDelaySec);
        TrafficAndHaltAnalyzer.AnalysisSnapshot s2 = tickContext(
                analyzer, 5L, 0.0, 500.0, 0, false, false, false, false, blank);
        assertEquals(TripState.UNEXPECTED_HALT, s2.state);
        assertEquals(2L, s2.totalUnexpectedHaltSec);
        assertEquals(0L, s2.totalTrafficDelaySec);
    }

    @Test
    public void sustainedUnexpectedHalt_raisesStationaryWarningAtThreshold() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 20L);
        analyzer.onTick(10L, 20.0, 500.0, 0, false, false);
        TrafficAndHaltAnalyzer.AnalysisSnapshot s1 = analyzer.onTick(5L, 0.0, 500.0, 0, false, false);
        assertFalse(s1.stationaryWarningActive);
        TrafficAndHaltAnalyzer.AnalysisSnapshot s2 = analyzer.onTick(20L, 0.0, 500.0, 0, false, false);
        assertEquals(TripState.UNEXPECTED_HALT, s2.state);
        assertEquals(17L, s2.totalUnexpectedHaltSec);
        assertTrue(s2.stationaryWarningActive);
    }

    @Test
    public void slowApproachToStop_isApproachNotCongestion() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        analyzer.onTick(10L, 20.0, 500.0, 0, false, false);
        TrafficAndHaltAnalyzer.AnalysisSnapshot s =
                analyzer.onTick(20L, 5.0, 60.0, 25, false, false);
        assertEquals(TripState.APPROACHING_STOP, s.state);
        assertEquals(0L, s.totalSlowCongestionSec);
        assertEquals(0L, s.totalTrafficDelaySec);
        assertEquals(30L, s.totalMovingSec);
    }

    @Test
    public void destinationDwell_isCountedInTotalDwellWithoutTrafficOrUnexpectedHalt() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        TrafficAndHaltAnalyzer.AnalysisSnapshot s = tickContext(
                analyzer, 40L, 1.0, 40.0, 25, true, true, true, false, TrafficEvidence.NONE);
        assertEquals(TripState.ARRIVAL_PENDING, s.state);
        assertTrue(s.arrivalPending);
        assertFalse(s.stationaryWarningActive);
        assertEquals(40L, s.totalStopDwellSec);
        assertEquals(0L, s.totalUnexpectedHaltSec);
        assertEquals(0L, s.totalTrafficDelaySec);
        assertEquals(40L, s.currentHaltDurationSec);
        assertEquals(40L, s.activeElapsedSec());
        TrafficAndHaltAnalyzer.AnalysisSnapshot confirmed = analyzer.confirmArrivalByUser();
        assertEquals(TripState.ARRIVED, confirmed.state);
        assertEquals(40L, confirmed.totalStopDwellSec);
    }

    @Test
    public void destinationDwell_isNotBilledAsUnexpectedHaltAfterLeavingGeofence() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        tickContext(analyzer, 20L, 1.0, 40.0, 0, true, true, true, false, TrafficEvidence.NONE);
        TrafficAndHaltAnalyzer.AnalysisSnapshot moving = tickContext(
                analyzer, 10L, 20.0, 500.0, 0, false, false, false, false, TrafficEvidence.NONE);
        assertEquals(TripState.MOVING, moving.state);
        assertEquals(20L, moving.totalStopDwellSec);
        assertEquals(10L, moving.totalMovingSec);
        assertEquals(0L, moving.totalUnexpectedHaltSec);
        assertEquals(0L, moving.totalTrafficDelaySec);
        assertEquals(0L, moving.currentHaltDurationSec);

        TrafficAndHaltAnalyzer second = new TrafficAndHaltAnalyzer(80.0, 180L);
        tickContext(second, 20L, 1.0, 40.0, 0, true, true, true, false, TrafficEvidence.NONE);
        TrafficAndHaltAnalyzer.AnalysisSnapshot outsidePause = tickContext(
                second, 5L, 0.0, 500.0, 0, false, false, false, false, TrafficEvidence.NONE);
        assertEquals(0L, outsidePause.totalUnexpectedHaltSec);
        assertEquals(0L, outsidePause.totalTrafficDelaySec);
        assertEquals(20L, outsidePause.totalStopDwellSec);
    }
}
