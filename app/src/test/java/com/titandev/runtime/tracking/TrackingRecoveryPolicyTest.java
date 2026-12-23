package com.titandev.runtime.tracking;

import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.JourneyOutcome;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure-Java tests for recovery validation, restore-status derivation and single-trip
 * Keep Interrupted / Discard resolution rules.
 */
public class TrackingRecoveryPolicyTest {

    private static TripEntity trip(JourneyStatus status) {
        return trip(status, "route_1", 5_000L);
    }

    private static TripEntity trip(JourneyStatus status, String routeId, long requestedAt) {
        return new TripEntity(
                routeId,
                null,
                Operator.KSRTC,
                ServiceClass.ORD,
                "stop_a",
                "stop_d",
                "stop_a",
                null,
                status,
                requestedAt,
                null,
                null,
                null,
                null,
                null,
                requestedAt + 1_800_000L,
                requestedAt + 2_400_000L,
                requestedAt + 2_100_000L,
                null,
                null,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.5,
                2,
                120L,
                30L,
                10L,
                25.0,
                45.0,
                1_800L,
                false,
                false);
    }

    private static TrackingRecoveryStore.RecoveryState snapshot(long tripId) {
        TrackingRecoveryStore.RecoveryState state = new TrackingRecoveryStore.RecoveryState();
        state.tripId = tripId;
        state.routeId = "route_1";
        state.serviceClass = "ORD";
        state.operator = "KSRTC";
        state.journeyStatus = "INTERRUPTED";
        state.liveJourneyStatus = "ACTIVE";
        state.requestedAtMillis = 5_000L;
        return state;
    }

    @Test
    public void determineRestoreMode_fullRestoreWhenIdentityAndGeometryMatch() {
        TripEntity trip = trip(JourneyStatus.ACTIVE);
        TrackingRecoveryStore.RecoveryState snapshot = snapshot(trip.tripId > 0 ? trip.tripId : 1L);
        // TripEntity created without explicit tripId uses 0 until inserted in Room.
        trip.tripId = 11L;
        snapshot.tripId = 11L;

        assertEquals(TrackingRecoveryPolicy.RestoreMode.FULL_RESTORE,
                TrackingRecoveryPolicy.determineRestoreMode(
                        snapshot, trip, "route_1", true, true));
    }

    @Test
    public void determineRestoreMode_missingOrInvalidIdentityOrGeometryIsRejectedSafely() {
        TripEntity trip = trip(JourneyStatus.ACTIVE);
        trip.tripId = 11L;
        TrackingRecoveryStore.RecoveryState snapshot = snapshot(11L);

        assertEquals(TrackingRecoveryPolicy.RestoreMode.INVALID,
                TrackingRecoveryPolicy.determineRestoreMode(snapshot, null,
                        "route_1", true, true));
        assertEquals(TrackingRecoveryPolicy.RestoreMode.INVALID,
                TrackingRecoveryPolicy.determineRestoreMode(snapshot, trip,
                        null, true, true));
        assertEquals(TrackingRecoveryPolicy.RestoreMode.INVALID,
                TrackingRecoveryPolicy.determineRestoreMode(snapshot, trip,
                        "route_2", true, true));
        assertEquals(TrackingRecoveryPolicy.RestoreMode.INVALID,
                TrackingRecoveryPolicy.determineRestoreMode(snapshot, trip,
                        "route_1", false, true));
        assertEquals(TrackingRecoveryPolicy.RestoreMode.INVALID,
                TrackingRecoveryPolicy.determineRestoreMode(snapshot, trip,
                        "route_1", true, false));

        TripEntity completed = trip(JourneyStatus.COMPLETED);
        completed.tripId = 11L;
        assertEquals(TrackingRecoveryPolicy.RestoreMode.INVALID,
                TrackingRecoveryPolicy.determineRestoreMode(snapshot, completed,
                        "route_1", true, true));

        TripEntity cancelled = trip(JourneyStatus.CANCELLED);
        cancelled.tripId = 11L;
        assertEquals(TrackingRecoveryPolicy.RestoreMode.INVALID,
                TrackingRecoveryPolicy.determineRestoreMode(snapshot, cancelled,
                        "route_1", true, true));

        assertEquals(TrackingRecoveryPolicy.RestoreMode.SAFE_WAITING,
                TrackingRecoveryPolicy.determineRestoreMode(null, trip,
                        "route_1", true, true));
    }

    @Test
    public void determineRestoreMode_mismatchedSnapshotFallsBackSafely() {
        TripEntity trip = trip(JourneyStatus.ACTIVE);
        trip.tripId = 11L;

        TrackingRecoveryStore.RecoveryState otherTrip = snapshot(12L);
        assertEquals(TrackingRecoveryPolicy.RestoreMode.INVALID,
                TrackingRecoveryPolicy.determineRestoreMode(
                        otherTrip, trip, "route_1", true, true));

        TrackingRecoveryStore.RecoveryState otherRoute = snapshot(11L);
        otherRoute.routeId = "route_2";
        assertEquals(TrackingRecoveryPolicy.RestoreMode.INVALID,
                TrackingRecoveryPolicy.determineRestoreMode(
                        otherRoute, trip, "route_1", true, true));

        TrackingRecoveryStore.RecoveryState olderRequest = snapshot(11L);
        olderRequest.requestedAtMillis = 4_000L;
        assertEquals(TrackingRecoveryPolicy.RestoreMode.INVALID,
                TrackingRecoveryPolicy.determineRestoreMode(
                        olderRequest, trip, "route_1", true, true));

        TrackingRecoveryStore.RecoveryState wrongClass = snapshot(11L);
        wrongClass.serviceClass = "SF";
        assertEquals(TrackingRecoveryPolicy.RestoreMode.INVALID,
                TrackingRecoveryPolicy.determineRestoreMode(
                        wrongClass, trip, "route_1", true, true));

        TrackingRecoveryStore.RecoveryState wrongOperator = snapshot(11L);
        wrongOperator.operator = "PRIVATE";
        assertEquals(TrackingRecoveryPolicy.RestoreMode.INVALID,
                TrackingRecoveryPolicy.determineRestoreMode(
                        wrongOperator, trip, "route_1", true, true));

        TrackingRecoveryStore.RecoveryState completedSnapshot = snapshot(11L);
        completedSnapshot.journeyStatus = "COMPLETED";
        assertEquals(TrackingRecoveryPolicy.RestoreMode.INVALID,
                TrackingRecoveryPolicy.determineRestoreMode(
                        completedSnapshot, trip, "route_1", true, true));

        TrackingRecoveryStore.RecoveryState corruptClass = snapshot(11L);
        corruptClass.serviceClass = "NOT_A_CLASS";
        assertEquals(TrackingRecoveryPolicy.RestoreMode.SAFE_WAITING,
                TrackingRecoveryPolicy.determineRestoreMode(
                        corruptClass, trip, "route_1", true, true));

        TrackingRecoveryStore.RecoveryState corruptOperator = snapshot(11L);
        corruptOperator.operator = "NOT_AN_OPERATOR";
        assertEquals(TrackingRecoveryPolicy.RestoreMode.SAFE_WAITING,
                TrackingRecoveryPolicy.determineRestoreMode(
                        corruptOperator, trip, "route_1", true, true));

        TrackingRecoveryStore.RecoveryState corruptStatus = snapshot(11L);
        corruptStatus.journeyStatus = "NOT_A_STATUS";
        assertEquals(TrackingRecoveryPolicy.RestoreMode.SAFE_WAITING,
                TrackingRecoveryPolicy.determineRestoreMode(
                        corruptStatus, trip, "route_1", true, true));

        TrackingRecoveryStore.RecoveryState corruptLiveStatus = snapshot(11L);
        corruptLiveStatus.liveJourneyStatus = "NOT_A_STATUS";
        assertEquals(TrackingRecoveryPolicy.RestoreMode.SAFE_WAITING,
                TrackingRecoveryPolicy.determineRestoreMode(
                        corruptLiveStatus, trip, "route_1", true, true));
    }

    @Test
    public void resolveRestoreStatus_preservesActivePausedAndWaitingStates() {
        TripEntity trip = trip(JourneyStatus.INTERRUPTED);
        trip.tripId = 11L;

        TrackingRecoveryStore.RecoveryState active = snapshot(11L);
        assertEquals(JourneyStatus.ACTIVE,
                TrackingRecoveryPolicy.resolveRestoreStatus(active, trip));

        TrackingRecoveryStore.RecoveryState paused = snapshot(11L);
        paused.paused = true;
        paused.liveJourneyStatus = "PAUSED";
        assertEquals(JourneyStatus.PAUSED,
                TrackingRecoveryPolicy.resolveRestoreStatus(paused, trip));

        TrackingRecoveryStore.RecoveryState pausedWithoutLive = snapshot(11L);
        pausedWithoutLive.liveJourneyStatus = null;
        pausedWithoutLive.paused = true;
        assertEquals(JourneyStatus.PAUSED,
                TrackingRecoveryPolicy.resolveRestoreStatus(pausedWithoutLive, trip));

        TrackingRecoveryStore.RecoveryState waiting = snapshot(11L);
        waiting.journeyStatus = "WAITING_AT_ORIGIN";
        waiting.liveJourneyStatus = null;
        assertEquals(JourneyStatus.WAITING_AT_ORIGIN,
                TrackingRecoveryPolicy.resolveRestoreStatus(waiting, trip));

        TrackingRecoveryStore.RecoveryState departure = snapshot(11L);
        departure.liveJourneyStatus = "PENDING_LOCATION_VERIFICATION";
        TripEntity boarded = trip(JourneyStatus.INTERRUPTED);
        boarded.tripId = 11L;
        boarded.observedOriginDepartureMillis = 9_000L;
        assertEquals(JourneyStatus.WAITING_FOR_DEPARTURE,
                TrackingRecoveryPolicy.resolveRestoreStatus(departure, boarded));

        TrackingRecoveryStore.RecoveryState movingWithoutLive = snapshot(11L);
        movingWithoutLive.journeyStatus = null;
        movingWithoutLive.liveJourneyStatus = null;
        movingWithoutLive.tripState = "MOVING";
        assertEquals(JourneyStatus.ACTIVE,
                TrackingRecoveryPolicy.resolveRestoreStatus(movingWithoutLive, trip));
    }

    @Test
    public void deriveWaitingStatus_usesRecordedEvidenceOnly() {
        TrackingRecoveryStore.RecoveryState snapshot = snapshot(11L);
        TripEntity waitingAtOrigin = trip(JourneyStatus.WAITING_AT_ORIGIN);
        waitingAtOrigin.tripId = 11L;
        assertEquals(JourneyStatus.WAITING_AT_ORIGIN,
                TrackingRecoveryPolicy.deriveWaitingStatus(snapshot, waitingAtOrigin));

        TripEntity waitingDeparture = trip(JourneyStatus.WAITING_FOR_DEPARTURE);
        waitingDeparture.tripId = 11L;
        assertEquals(JourneyStatus.WAITING_FOR_DEPARTURE,
                TrackingRecoveryPolicy.deriveWaitingStatus(snapshot, waitingDeparture));

        TripEntity departed = trip(JourneyStatus.INTERRUPTED);
        departed.tripId = 11L;
        departed.inferredOriginDepartureMillis = 4_000L;
        assertEquals(JourneyStatus.WAITING_FOR_DEPARTURE,
                TrackingRecoveryPolicy.deriveWaitingStatus(snapshot, departed));

        TrackingRecoveryStore.RecoveryState progressOnly = snapshot(11L);
        progressOnly.distanceAlongRouteKm = 0.5;
        assertEquals(JourneyStatus.WAITING_FOR_DEPARTURE,
                TrackingRecoveryPolicy.deriveWaitingStatus(
                        progressOnly, trip(JourneyStatus.INTERRUPTED)));

        assertEquals(JourneyStatus.WAITING_AT_ORIGIN,
                TrackingRecoveryPolicy.deriveWaitingStatus(
                        snapshot, trip(JourneyStatus.INTERRUPTED)));
        assertEquals(JourneyStatus.WAITING_AT_ORIGIN,
                TrackingRecoveryPolicy.deriveWaitingStatus(null, null));
    }

    @Test
    public void applyResolution_updatesOnlySelectedTripAndRetainsTripOwnedData() {
        TripEntity selected = trip(JourneyStatus.ACTIVE);
        selected.tripId = 11L;
        selected.alightingStopId = "stop_b";
        selected.actualAlightingMillis = 7_000L;
        selected.actualCompletionMillis = 8_000L;
        selected.actualArrivalMillis = 8_000L;
        selected.arrivalDeviationMinutes = 2;
        selected.totalMovingSec = 120L;
        selected.totalStopDwellSec = 30L;
        selected.totalTrafficDelaySec = 10L;
        selected.avgSpeedKmh = 25.0;
        selected.topSpeedKmh = 45.0;
        selected.livePredictedArrivalMillis = 9_000L;

        TripEntity unrelated = trip(JourneyStatus.ACTIVE);
        unrelated.tripId = 12L;
        unrelated.totalMovingSec = 999L;

        assertTrue(TrackingRecoveryPolicy.applyResolution(
                selected, JourneyStatus.INTERRUPTED));
        assertEquals(JourneyStatus.INTERRUPTED, selected.journeyStatus);
        assertEquals(JourneyOutcome.INTERRUPTED, selected.journeyOutcome);
        assertNull(selected.alightingStopId);
        assertNull(selected.actualAlightingMillis);
        assertNull(selected.actualCompletionMillis);
        assertNull(selected.actualArrivalMillis);
        assertNull(selected.arrivalDeviationMinutes);
        // Trip-owned history/telemetry and prediction stay intact.
        assertEquals(120L, selected.totalMovingSec);
        assertEquals(30L, selected.totalStopDwellSec);
        assertEquals(10L, selected.totalTrafficDelaySec);
        assertEquals(25.0, selected.avgSpeedKmh, 1e-9);
        assertEquals(45.0, selected.topSpeedKmh, 1e-9);
        assertEquals(Long.valueOf(9_000L), selected.livePredictedArrivalMillis);
        assertEquals(11L, selected.tripId);
        assertEquals("route_1", selected.routeId);
        // Unrelated trips are untouched.
        assertEquals(JourneyStatus.ACTIVE, unrelated.journeyStatus);
        assertEquals(999L, unrelated.totalMovingSec);
        assertEquals(12L, unrelated.tripId);

        // A second call is idempotent and reports no rewrite.
        assertFalse(TrackingRecoveryPolicy.applyResolution(
                selected, JourneyStatus.INTERRUPTED));
    }

    @Test
    public void applyResolution_discardCancelsSelectedTripWithoutDeleting() {
        TripEntity selected = trip(JourneyStatus.PAUSED);
        selected.tripId = 11L;
        selected.totalMovingSec = 55L;

        assertTrue(TrackingRecoveryPolicy.applyResolution(
                selected, JourneyStatus.CANCELLED));
        assertEquals(JourneyStatus.CANCELLED, selected.journeyStatus);
        assertEquals(JourneyOutcome.CANCELLED, selected.journeyOutcome);
        assertEquals(55L, selected.totalMovingSec);
        assertEquals(11L, selected.tripId);
        assertEquals("route_1", selected.routeId);

        assertFalse(TrackingRecoveryPolicy.applyResolution(
                selected, JourneyStatus.INTERRUPTED));
        assertFalse(TrackingRecoveryPolicy.applyResolution(
                selected, JourneyStatus.CANCELLED));
        assertEquals(JourneyStatus.CANCELLED, selected.journeyStatus);
    }

    @Test
    public void applyResolution_neverRewritesTerminalOrMissingTrips() {
        assertFalse(TrackingRecoveryPolicy.applyResolution(null, JourneyStatus.INTERRUPTED));

        TripEntity completed = trip(JourneyStatus.COMPLETED);
        completed.tripId = 11L;
        completed.journeyOutcome = JourneyOutcome.DESTINATION_REACHED;
        completed.actualCompletionMillis = 8_000L;
        assertFalse(TrackingRecoveryPolicy.applyResolution(
                completed, JourneyStatus.INTERRUPTED));
        assertEquals(JourneyStatus.COMPLETED, completed.journeyStatus);
        assertEquals(JourneyOutcome.DESTINATION_REACHED, completed.journeyOutcome);
        assertEquals(Long.valueOf(8_000L), completed.actualCompletionMillis);

        TripEntity cancelled = trip(JourneyStatus.CANCELLED);
        cancelled.tripId = 13L;
        assertFalse(TrackingRecoveryPolicy.applyResolution(
                cancelled, JourneyStatus.CANCELLED));
        assertEquals(JourneyStatus.CANCELLED, cancelled.journeyStatus);
    }

    @Test(expected = IllegalArgumentException.class)
    public void applyResolution_rejectsUnsupportedTargetStatus() {
        TripEntity selected = trip(JourneyStatus.ACTIVE);
        selected.tripId = 11L;
        TrackingRecoveryPolicy.applyResolution(selected, JourneyStatus.COMPLETED);
    }
}
