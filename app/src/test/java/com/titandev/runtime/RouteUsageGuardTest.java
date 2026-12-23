package com.titandev.runtime;

import com.titandev.runtime.data.local.RouteUsageGuard;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.TripState;
import com.titandev.runtime.tracking.TrackingRecoveryStore;
import com.titandev.runtime.tracking.TrackingSessionStore;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteUsageGuardTest {

    private static TripEntity trip(String routeId, JourneyStatus status) {
        TripEntity trip = new TripEntity(
                routeId,
                null,
                Operator.KSRTC,
                ServiceClass.ORD,
                "stop_a",
                "stop_b",
                "stop_a",
                null,
                status,
                1_000L,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                EtaEstimateSource.UNAVAILABLE,
                0.0,
                1,
                0L,
                0L,
                0L,
                0.0,
                0.0,
                0L,
                false,
                false);
        trip.tripId = 11L;
        return trip;
    }

    private static TrackingRecoveryStore.RecoveryState recovery(
            long tripId, String routeId, JourneyStatus status) {
        TrackingRecoveryStore.RecoveryState state =
                new TrackingRecoveryStore.RecoveryState();
        state.tripId = tripId;
        state.routeId = routeId;
        state.journeyStatus = status.name();
        return state;
    }

    private static TrackingSessionStore.LiveSnapshot live(
            String routeId,
            JourneyStatus status,
            boolean finalized,
            boolean tracking,
            boolean paused) {
        return new TrackingSessionStore.LiveSnapshot(
                routeId,
                tracking,
                paused,
                TripState.WAITING,
                0.0,
                0,
                0L,
                0L,
                0L,
                0L,
                0L,
                false,
                HaltReason.NONE,
                false,
                0.0,
                0.0,
                11L,
                status,
                finalized,
                1_000L);
    }

    @Test
    public void everyRecoverablePersistedStatusBlocksOnlyItsRoute() {
        List<JourneyStatus> recoverable = Arrays.asList(
                JourneyStatus.PENDING_LOCATION_VERIFICATION,
                JourneyStatus.WAITING_AT_ORIGIN,
                JourneyStatus.WAITING_FOR_DEPARTURE,
                JourneyStatus.ACTIVE,
                JourneyStatus.PAUSED);
        for (JourneyStatus status : recoverable) {
            List<TripEntity> trips = Collections.singletonList(trip("routeA", status));
            assertTrue(status.name(),
                    RouteUsageGuard.isRouteInUse(
                            "routeA", trips, null, null, null));
            assertFalse(status.name(),
                    RouteUsageGuard.isRouteInUse(
                            "routeB", trips, null, null, null));
        }
    }

    @Test
    public void terminalTripsDoNotBlockRouteEdits() {
        List<TripEntity> trips = Arrays.asList(
                trip("routeA", JourneyStatus.COMPLETED),
                trip("routeA", JourneyStatus.CANCELLED),
                trip("routeA", JourneyStatus.INTERRUPTED));
        assertFalse(RouteUsageGuard.isRouteInUse("routeA", trips, null, null, null));
    }

    @Test
    public void pendingRecoverySnapshotBlocksAfterTripIsMarkedInterrupted() {
        // LiveTrackingService may mark the trip INTERRUPTED while its recovery snapshot still
        // awaits a user decision; the snapshot must keep the route protected.
        TrackingRecoveryStore.RecoveryState state =
                recovery(11L, "routeA", JourneyStatus.INTERRUPTED);
        assertTrue(RouteUsageGuard.isRouteInUse(
                "routeA",
                Collections.singletonList(trip("routeA", JourneyStatus.INTERRUPTED)),
                Collections.singletonList(state),
                null,
                null));
        assertFalse(RouteUsageGuard.isRouteInUse(
                "routeB",
                Collections.singletonList(trip("routeA", JourneyStatus.INTERRUPTED)),
                Collections.singletonList(state),
                null,
                null));
    }

    @Test
    public void legacyRecoverySnapshotResolvesRouteFromTripRow() {
        TrackingRecoveryStore.RecoveryState legacy = recovery(11L, null, JourneyStatus.INTERRUPTED);
        Map<Long, String> routesByTrip = new HashMap<>();
        routesByTrip.put(11L, "routeA");
        assertTrue(RouteUsageGuard.isRouteInUse(
                "routeA", null, Collections.singletonList(legacy), routesByTrip, null));
        assertFalse(RouteUsageGuard.isRouteInUse(
                "routeB", null, Collections.singletonList(legacy), routesByTrip, null));
    }

    @Test
    public void resolvedRecoverySnapshotsDoNotBlockRouteEdits() {
        List<TrackingRecoveryStore.RecoveryState> resolved = Arrays.asList(
                recovery(11L, "routeA", JourneyStatus.COMPLETED),
                recovery(12L, "routeA", JourneyStatus.CANCELLED));
        assertFalse(RouteUsageGuard.isRouteInUse("routeA", null, resolved, null, null));
    }

    @Test
    public void activeOrPausedLiveSessionBlocksUntilFinalized() {
        assertTrue(RouteUsageGuard.isRouteInUse(
                "routeA",
                null,
                null,
                null,
                live("routeA", JourneyStatus.ACTIVE, false, true, false)));
        assertTrue(RouteUsageGuard.isRouteInUse(
                "routeA",
                null,
                null,
                null,
                live("routeA", JourneyStatus.PAUSED, false, false, true)));
        assertFalse(RouteUsageGuard.isRouteInUse(
                "routeA",
                null,
                null,
                null,
                live("routeA", JourneyStatus.ACTIVE, true, false, false)));
        assertFalse(RouteUsageGuard.isRouteInUse(
                "routeA",
                null,
                null,
                null,
                live("routeA", JourneyStatus.INTERRUPTED, false, false, false)));
        assertFalse(RouteUsageGuard.isRouteInUse(
                "routeB",
                null,
                null,
                null,
                live("routeA", JourneyStatus.ACTIVE, false, true, false)));
    }

    @Test
    public void blankRouteIdIsNeverReportedInUse() {
        assertFalse(RouteUsageGuard.isRouteInUse(
                "  ",
                Collections.singletonList(trip("routeA", JourneyStatus.ACTIVE)),
                null,
                null,
                live("routeA", JourneyStatus.ACTIVE, false, true, false)));
        assertFalse(RouteUsageGuard.isRouteInUse(null, null, null, null, null));
    }
}
