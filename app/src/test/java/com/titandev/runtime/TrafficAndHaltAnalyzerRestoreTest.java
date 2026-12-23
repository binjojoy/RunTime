package com.titandev.runtime;

import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.TrafficAndHaltAnalyzer;
import com.titandev.runtime.domain.TripState;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure-Java tests for validating/restoring analyzer counters across process death without
 * adding wall-clock or missing-interval time.
 */
public class TrafficAndHaltAnalyzerRestoreTest {

    private static TrafficAndHaltAnalyzer.RestoreState restoreState(
            TripState current,
            TripState lastMoving,
            long movingSec,
            long dwellSec,
            long trafficSec,
            long unexpectedSec,
            long currentHaltSec,
            long currentStopDwellSec,
            boolean arrivalPending) {
        return new TrafficAndHaltAnalyzer.RestoreState(
                current,
                lastMoving,
                HaltReason.NONE,
                movingSec,
                dwellSec,
                trafficSec,
                unexpectedSec,
                0L,
                currentHaltSec,
                currentStopDwellSec,
                0L,
                0L,
                false,
                arrivalPending,
                current == TripState.ARRIVAL_PENDING);
    }

    @Test
    public void exportAndRestore_preserveCountersWithoutAddingGapTime() {
        TrafficAndHaltAnalyzer original = new TrafficAndHaltAnalyzer(80.0, 180L);
        original.onTick(10L, 20.0, 500.0, 0, false, false);
        original.onTick(30L, 0.5, 20.0, 25, false, false);

        TrafficAndHaltAnalyzer.RestoreState exported = original.exportState();
        TrafficAndHaltAnalyzer restored = new TrafficAndHaltAnalyzer(80.0, 180L);

        assertTrue(restored.restore(exported));
        TrafficAndHaltAnalyzer.AnalysisSnapshot afterRestore = restored.snapshot();
        TrafficAndHaltAnalyzer.AnalysisSnapshot beforeRestore = original.snapshot();
        TrafficAndHaltAnalyzer.RestoreState afterRestoreState = restored.exportState();

        assertEquals(beforeRestore.state, afterRestore.state);
        assertEquals(beforeRestore.activeHaltReason, afterRestore.activeHaltReason);
        assertEquals(beforeRestore.totalMovingSec, afterRestore.totalMovingSec);
        assertEquals(beforeRestore.totalStopDwellSec, afterRestore.totalStopDwellSec);
        assertEquals(beforeRestore.totalTrafficDelaySec, afterRestore.totalTrafficDelaySec);
        assertEquals(beforeRestore.totalUnexpectedHaltSec, afterRestore.totalUnexpectedHaltSec);
        assertEquals(beforeRestore.totalSlowCongestionSec, afterRestore.totalSlowCongestionSec);
        assertEquals(beforeRestore.currentHaltDurationSec,
                afterRestore.currentHaltDurationSec);
        assertEquals(beforeRestore.arrivalPending, afterRestore.arrivalPending);
        assertEquals(beforeRestore.nearDestination, afterRestore.nearDestination);
        assertEquals(exported.currentStopDwellSec, afterRestoreState.currentStopDwellSec);
        assertEquals(exported.destinationStationarySec,
                afterRestoreState.destinationStationarySec);
        assertEquals(exported.lastMovingState, afterRestoreState.lastMovingState);
        assertEquals(exported.activeHaltReason, afterRestoreState.activeHaltReason);

        // The next tick adds only its own delta, never the unknown process-death gap.
        TrafficAndHaltAnalyzer.AnalysisSnapshot next =
                restored.onTick(5L, 20.0, 500.0, 0, false, false);
        assertEquals(beforeRestore.totalMovingSec + 5L, next.totalMovingSec);
        assertEquals(beforeRestore.totalStopDwellSec, next.totalStopDwellSec);
        assertEquals(beforeRestore.totalTrafficDelaySec, next.totalTrafficDelaySec);
        assertEquals(beforeRestore.totalUnexpectedHaltSec, next.totalUnexpectedHaltSec);
    }

    @Test
    public void restore_rejectsNullAndArrivedState() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        assertFalse(analyzer.restore(null));

        TrafficAndHaltAnalyzer.RestoreState arrived = restoreState(
                TripState.ARRIVED, TripState.MOVING, 10L, 0L, 0L, 0L, 0L, 0L, false);
        assertFalse(analyzer.restore(arrived));
        assertEquals(TripState.WAITING, analyzer.getCurrentState());
        assertEquals(0L, analyzer.getTotalMovingSec());
    }

    @Test
    public void restore_rejectsNegativeOrInconsistentCounters() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);

        assertFalse(analyzer.restore(restoreState(
                TripState.MOVING, TripState.MOVING, -1L, 0L, 0L, 0L, 0L, 0L, false)));
        assertFalse(analyzer.restore(restoreState(
                TripState.MOVING, TripState.MOVING, 10L, 0L, -1L, 0L, 0L, 0L, false)));
        assertFalse(analyzer.restore(restoreState(
                TripState.MOVING, TripState.MOVING, 10L, 5L, 0L, 0L, 0L, 6L, false)));
        assertFalse(analyzer.restore(restoreState(
                TripState.UNEXPECTED_HALT, TripState.MOVING,
                10L, 0L, 0L, 10L, 500L, 0L, false)));
        // ARRIVAL_PENDING state requires the matching arrivalPending flag.
        assertFalse(analyzer.restore(restoreState(
                TripState.ARRIVAL_PENDING, TripState.MOVING,
                10L, 10L, 0L, 0L, 10L, 10L, false)));
        assertFalse(analyzer.restore(restoreState(
                TripState.MOVING, TripState.MOVING,
                10L, 0L, 0L, 0L, 0L, 0L, true)));

        // Rejected restores leave the analyzer untouched.
        assertEquals(TripState.WAITING, analyzer.getCurrentState());
        assertEquals(0L, analyzer.getTotalMovingSec());
    }

    @Test
    public void restore_arrivalPendingSetsContextAndPreservesFlag() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        TrafficAndHaltAnalyzer.RestoreState state = restoreState(
                TripState.ARRIVAL_PENDING, TripState.MOVING,
                5L, 15L, 0L, 0L, 15L, 15L, true);

        assertTrue(analyzer.restore(state));
        TrafficAndHaltAnalyzer.AnalysisSnapshot snapshot = analyzer.snapshot();
        assertEquals(TripState.ARRIVAL_PENDING, snapshot.state);
        assertTrue(snapshot.arrivalPending);
        assertTrue(snapshot.nearDestination);
        assertEquals(5L, snapshot.totalMovingSec);
        assertEquals(15L, snapshot.totalStopDwellSec);
    }

    @Test
    public void restore_stationaryWarningRequiresCurrentHaltAndThreshold() {
        TrafficAndHaltAnalyzer halted = new TrafficAndHaltAnalyzer(80.0, 180L);
        TrafficAndHaltAnalyzer.RestoreState warningState = new TrafficAndHaltAnalyzer.RestoreState(
                TripState.UNEXPECTED_HALT,
                TripState.MOVING,
                HaltReason.UNEXPECTED_HALT,
                10L, 0L, 0L, 190L, 0L,
                200L, 0L, 0L, 0L,
                true, false, false);

        assertTrue(halted.restore(warningState));
        assertTrue(halted.snapshot().stationaryWarningActive);
        assertEquals(HaltReason.UNEXPECTED_HALT, halted.snapshot().activeHaltReason);

        TrafficAndHaltAnalyzer moving = new TrafficAndHaltAnalyzer(80.0, 180L);
        TrafficAndHaltAnalyzer.RestoreState movingState = new TrafficAndHaltAnalyzer.RestoreState(
                TripState.MOVING,
                TripState.MOVING,
                HaltReason.NONE,
                200L, 0L, 0L, 0L, 0L,
                200L, 0L, 0L, 0L,
                true, false, false);
        assertTrue(moving.restore(movingState));
        assertFalse(moving.snapshot().stationaryWarningActive);
    }

    @Test
    public void restore_sanitizesInvalidLastMovingStateAndRecomputesHaltReason() {
        TrafficAndHaltAnalyzer analyzer = new TrafficAndHaltAnalyzer(80.0, 180L);
        TrafficAndHaltAnalyzer.RestoreState state = new TrafficAndHaltAnalyzer.RestoreState(
                TripState.BOARDING_DWELL,
                TripState.WAITING,
                HaltReason.NONE,
                10L, 20L, 0L, 0L, 0L,
                20L, 20L, 0L, 0L,
                false, false, false);

        assertTrue(analyzer.restore(state));
        TrafficAndHaltAnalyzer.RestoreState exported = analyzer.exportState();
        assertEquals(TripState.MOVING, exported.lastMovingState);
        assertEquals(HaltReason.BOARDING_DWELL, exported.activeHaltReason);
        assertEquals(TripState.BOARDING_DWELL, exported.currentState);
    }
}
