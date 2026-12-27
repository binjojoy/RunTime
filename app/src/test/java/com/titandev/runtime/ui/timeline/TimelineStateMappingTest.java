package com.titandev.runtime.ui.timeline;

import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.TrackingQuality;
import com.titandev.runtime.domain.TripState;
import com.titandev.runtime.tracking.TrackingSessionStore;

import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TimelineStateMappingTest {

    @Test
    public void legacyUiStateConstructorKeepsHonestLiveDefaults() {
        TimelineViewModel.TimelineUiState state = legacyState();

        assertTrue(state.gpsAvailable);
        assertTrue(Double.isNaN(state.gpsAccuracyMeters));
        assertFalse(state.simulationFeedActive);
        assertEquals(0L, state.currentHaltDurationSec);
        assertFalse(state.stationaryWarningActive);
        assertFalse(state.offRoute);
        assertTrue(Double.isNaN(state.bearingDegrees));
        assertNull(state.currentStopId);
        assertNull(state.nextStopId);
        assertEquals(0L, state.tripId);
        assertEquals(0.0, state.distanceAlongRouteKm, 1e-9);
        assertEquals(0.0, state.distanceTravelledMeters, 1e-9);
        assertEquals(0.0, state.distanceKm, 1e-9);
        assertEquals(0.0, state.topSpeedKmh, 1e-9);
    }

    @Test
    public void extendedUiStateConstructorMapsEveryLiveSnapshotFieldVerbatim() {
        TimelineViewModel.TimelineUiState state = new TimelineViewModel.TimelineUiState(
                "Origin \u2192 Hub",
                ServiceClass.FP,
                Operator.KSRTC,
                "Bus 1",
                Collections.emptyList(),
                true,
                false,
                TripState.MOVING,
                38.5,
                120L,
                30L,
                15L,
                1,
                120L,
                JourneyStatus.ACTIVE,
                false,
                "",
                0L,
                false,
                1000L,
                TrackingQuality.OK,
                false,
                0L,
                0L,
                850.0,
                4200.0,
                0.45,
                HaltReason.NONE,
                false,
                "",
                false,
                false,
                null,
                null,
                true,
                8.5,
                true,
                0L,
                false,
                false,
                95.0,
                "stop-1",
                "stop-2",
                77L,
                3.4,
                5120.0,
                8.5,
                54.0);

        assertEquals(38.5, state.speedKmh, 1e-9);
        assertEquals(1, state.currentStopIndex);
        assertTrue(state.gpsAvailable);
        assertEquals(8.5, state.gpsAccuracyMeters, 1e-9);
        assertTrue(state.simulationFeedActive);
        assertEquals(0L, state.currentHaltDurationSec);
        assertFalse(state.stationaryWarningActive);
        assertFalse(state.offRoute);
        assertEquals(95.0, state.bearingDegrees, 1e-9);
        assertEquals("stop-1", state.currentStopId);
        assertEquals("stop-2", state.nextStopId);
        assertEquals(77L, state.tripId);
        assertEquals(3.4, state.distanceAlongRouteKm, 1e-9);
        assertEquals(5120.0, state.distanceTravelledMeters, 1e-9);
        assertEquals(8.5, state.distanceKm, 1e-9);
        assertEquals(54.0, state.topSpeedKmh, 1e-9);
    }

    @Test
    public void reattachableSnapshotRequiresMatchingRouteRecoverableAndNotFinalized() {
        TrackingSessionStore.LiveSnapshot active = snapshot(
                "route-1", JourneyStatus.ACTIVE, false, true);
        assertTrue(TimelineViewModel.isReattachableSnapshot(active, "route-1"));
        // Repeated checks stay true so recreating the Activity re-attaches the same session
        // instead of starting a duplicate trip.
        assertTrue(TimelineViewModel.isReattachableSnapshot(active, "route-1"));

        assertFalse(TimelineViewModel.isReattachableSnapshot(active, "route-2"));
        assertFalse(TimelineViewModel.isReattachableSnapshot(active, null));

        TrackingSessionStore.LiveSnapshot finalized = snapshot(
                "route-1", JourneyStatus.COMPLETED, true, true);
        assertFalse(TimelineViewModel.isReattachableSnapshot(finalized, "route-1"));

        TrackingSessionStore.LiveSnapshot cancelled = snapshot(
                "route-1", JourneyStatus.CANCELLED, false, false);
        assertFalse(TimelineViewModel.isReattachableSnapshot(cancelled, "route-1"));

        TrackingSessionStore.LiveSnapshot interrupted = snapshot(
                "route-1", JourneyStatus.INTERRUPTED, false, false);
        assertFalse(TimelineViewModel.isReattachableSnapshot(interrupted, "route-1"));

        TrackingSessionStore.LiveSnapshot pause = snapshot(
                "route-1", JourneyStatus.PAUSED, false, false);
        assertTrue(TimelineViewModel.isReattachableSnapshot(pause, "route-1"));

        assertFalse(TimelineViewModel.isReattachableSnapshot(null, "route-1"));
    }

    private static TimelineViewModel.TimelineUiState legacyState() {
        return new TimelineViewModel.TimelineUiState(
                "Origin \u2192 Hub",
                ServiceClass.ORD,
                Operator.KSRTC,
                "",
                Collections.emptyList(),
                false,
                false,
                TripState.WAITING,
                0.0,
                0L,
                0L,
                0L,
                -1,
                0L,
                JourneyStatus.CANCELLED,
                false,
                "",
                0L,
                false,
                0L,
                TrackingQuality.OK,
                false,
                0L,
                0L,
                Double.NaN,
                0.0,
                0.0,
                HaltReason.NONE,
                false,
                "",
                false,
                false,
                null,
                null);
    }

    private static TrackingSessionStore.LiveSnapshot snapshot(
            String routeId,
            JourneyStatus status,
            boolean finalized,
            boolean tracking) {
        return new TrackingSessionStore.LiveSnapshot(
                routeId,
                tracking,
                false,
                TripState.MOVING,
                25.0,
                1,
                60L,
                120L,
                10L,
                0L,
                0L,
                false,
                HaltReason.NONE,
                false,
                40.0,
                2.5,
                12L,
                status,
                finalized,
                5000L);
    }
}
