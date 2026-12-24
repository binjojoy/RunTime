package com.titandev.runtime.tracking;

import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.StopAlightDecision;
import com.titandev.runtime.domain.TrackingQuality;
import com.titandev.runtime.domain.TripState;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure-Java tests for preserving and safely re-evaluating a pending Stop Trip / alighting
 * choice across process death.
 */
public class PendingStopRecoveryPolicyTest {

    private static final long NOW = 1_700_000_000_000L;
    private static final long REQUEST = NOW - 60_000L;

    private static List<PendingStopRecoveryPolicy.StopInfo> stops() {
        return Arrays.asList(
                new PendingStopRecoveryPolicy.StopInfo("stop_a", "Stop A", true),
                new PendingStopRecoveryPolicy.StopInfo("stop_b", "Stop B", true),
                new PendingStopRecoveryPolicy.StopInfo("stop_c", "Stop C", true),
                new PendingStopRecoveryPolicy.StopInfo("stop_d", "Stop D", true));
    }

    private static PendingStopRecoveryPolicy.PendingRequest candidate() {
        return PendingStopRecoveryPolicy.PendingRequest.alight(
                2, "stop_c", "Stop C", REQUEST);
    }

    private static StopAlightDecision.Input validFreshInput() {
        StopAlightDecision.Input input = new StopAlightDecision.Input();
        input.sessionActive = true;
        input.journeyStatus = JourneyStatus.ACTIVE;
        input.paused = false;
        input.finalizing = false;
        input.gpsAvailable = true;
        input.trackingQuality = TrackingQuality.OK;
        input.accuracyMeters = 8.0;
        input.offRoute = false;
        input.stopCount = 4;
        input.matchedStopIndex = 2;
        input.distanceToMatchedStopMeters = 12.0;
        input.stopRadiusMeters = 80.0;
        input.matchedStopHasCoordinates = true;
        input.insideStopIndex = 2;
        input.activeStopLogStopIndex = 2;
        input.boardingStopIndex = 0;
        input.lastReachedStopIndex = 2;
        input.speedKmh = 0.0;
        input.analyzerState = TripState.BOARDING_DWELL;
        input.currentHaltDurationSec = 15L;
        input.stationaryWarningActive = false;
        input.activeHaltReason = HaltReason.BOARDING_DWELL;
        input.lastObservedHaltAtStop = HaltReason.BOARDING_DWELL;
        return input;
    }

    private static TrackingRecoveryStore.RecoveryState snapshotWithCandidate() {
        TrackingRecoveryStore.RecoveryState state = new TrackingRecoveryStore.RecoveryState();
        state.tripId = 7L;
        state.routeId = "route_1";
        state.journeyStatus = "INTERRUPTED";
        state.liveJourneyStatus = "ACTIVE";
        state.movingSec = 120L;
        state.distanceTravelledMeters = 950.0;
        state.stopConfirmationPending = true;
        state.pendingAlightCandidate = true;
        state.pendingAlightStopIndex = 2;
        state.pendingAlightStopId = "stop_c";
        state.pendingAlightStopName = "Stop C";
        state.pendingStopRequestMillis = REQUEST;
        return state;
    }

    @Test
    public void validateStored_acceptsMatchingMappedIntermediateCandidate() {
        PendingStopRecoveryPolicy.Decision decision =
                PendingStopRecoveryPolicy.validateStored(
                        candidate(), "route_1", "route_1", stops(), NOW);

        assertEquals(PendingStopRecoveryPolicy.Outcome.VALID_ALIGHT_CANDIDATE,
                decision.outcome);
        assertEquals(PendingStopRecoveryPolicy.ClearReason.NONE, decision.clearReason);
        assertTrue(decision.canRestore());
        assertNotNull(decision.request);
        assertEquals(2, decision.request.alightStopIndex);
        assertEquals("stop_c", decision.request.alightStopId);
        assertEquals("Stop C", decision.request.alightStopName);
        assertEquals(REQUEST, decision.request.requestMillis);
    }

    @Test
    public void validateStored_discardsRouteMismatchInvalidIndexStopIdMissingStopAndStale() {
        assertDiscarded(
                PendingStopRecoveryPolicy.validateStored(
                        candidate(), "route_other", "route_1", stops(), NOW),
                PendingStopRecoveryPolicy.ClearReason.ROUTE_MISMATCH);
        assertDiscarded(
                PendingStopRecoveryPolicy.validateStored(
                        candidate(), "route_1", null, stops(), NOW),
                PendingStopRecoveryPolicy.ClearReason.ROUTE_MISMATCH);

        assertDiscarded(
                PendingStopRecoveryPolicy.validateStored(
                        PendingStopRecoveryPolicy.PendingRequest.alight(
                                -1, "stop_c", "Stop C", REQUEST),
                        "route_1", "route_1", stops(), NOW),
                PendingStopRecoveryPolicy.ClearReason.INVALID_CANDIDATE);
        assertDiscarded(
                PendingStopRecoveryPolicy.validateStored(
                        PendingStopRecoveryPolicy.PendingRequest.alight(
                                9, "stop_c", "Stop C", REQUEST),
                        "route_1", "route_1", stops(), NOW),
                PendingStopRecoveryPolicy.ClearReason.INVALID_CANDIDATE);
        assertDiscarded(
                PendingStopRecoveryPolicy.validateStored(
                        PendingStopRecoveryPolicy.PendingRequest.alight(
                                2, null, "Stop C", REQUEST),
                        "route_1", "route_1", stops(), NOW),
                PendingStopRecoveryPolicy.ClearReason.INVALID_CANDIDATE);

        assertDiscarded(
                PendingStopRecoveryPolicy.validateStored(
                        PendingStopRecoveryPolicy.PendingRequest.alight(
                                2, "stop_changed", "Stop C", REQUEST),
                        "route_1", "route_1", stops(), NOW),
                PendingStopRecoveryPolicy.ClearReason.STOP_CHANGED);
        assertDiscarded(
                PendingStopRecoveryPolicy.validateStored(
                        PendingStopRecoveryPolicy.PendingRequest.alight(
                                2, "stop_c", "Renamed Stop", REQUEST),
                        "route_1", "route_1", stops(), NOW),
                PendingStopRecoveryPolicy.ClearReason.STOP_CHANGED);

        List<PendingStopRecoveryPolicy.StopInfo> missingStop = Arrays.asList(
                new PendingStopRecoveryPolicy.StopInfo("stop_a", "Stop A", true),
                new PendingStopRecoveryPolicy.StopInfo("stop_b", "Stop B", true),
                null,
                new PendingStopRecoveryPolicy.StopInfo("stop_d", "Stop D", true));
        assertDiscarded(
                PendingStopRecoveryPolicy.validateStored(
                        candidate(), "route_1", "route_1", missingStop, NOW),
                PendingStopRecoveryPolicy.ClearReason.STOP_MISSING);
        assertDiscarded(
                PendingStopRecoveryPolicy.validateStored(
                        candidate(), "route_1", "route_1", Arrays.asList(
                                new PendingStopRecoveryPolicy.StopInfo("stop_a", "Stop A", true),
                                new PendingStopRecoveryPolicy.StopInfo("stop_b", "Stop B", true),
                                new PendingStopRecoveryPolicy.StopInfo("stop_c", "Stop C", false),
                                new PendingStopRecoveryPolicy.StopInfo("stop_d", "Stop D", true)),
                        NOW),
                PendingStopRecoveryPolicy.ClearReason.STOP_CHANGED);

        long staleNow = REQUEST + PendingStopRecoveryPolicy.MAX_PENDING_REQUEST_AGE_MILLIS + 1L;
        assertDiscarded(
                PendingStopRecoveryPolicy.validateStored(
                        candidate(), "route_1", "route_1", stops(), staleNow),
                PendingStopRecoveryPolicy.ClearReason.STALE_REQUEST);
        assertDiscarded(
                PendingStopRecoveryPolicy.validateStored(
                        PendingStopRecoveryPolicy.PendingRequest.alight(
                                2, "stop_c", "Stop C", 0L),
                        "route_1", "route_1", stops(), NOW),
                PendingStopRecoveryPolicy.ClearReason.INVALID_REQUEST);
    }

    @Test
    public void genericPendingRequest_neverInventsStopNameOrAlightingId() {
        TrackingRecoveryStore.RecoveryState snapshot = snapshotWithCandidate();
        snapshot.pendingAlightCandidate = false;
        // Stray fields must not be treated as a named candidate.
        snapshot.pendingAlightStopIndex = 2;
        snapshot.pendingAlightStopId = "stop_c";
        snapshot.pendingAlightStopName = "Stop C";

        PendingStopRecoveryPolicy.PendingRequest request =
                PendingStopRecoveryPolicy.fromSnapshot(snapshot);
        assertNotNull(request);
        assertFalse(request.alightCandidate);
        assertEquals(-1, request.alightStopIndex);
        assertNull(request.alightStopId);
        assertNull(request.alightStopName);
        assertEquals(REQUEST, request.requestMillis);

        PendingStopRecoveryPolicy.Decision decision =
                PendingStopRecoveryPolicy.evaluateAfterFreshFix(
                        request, "route_1", "route_1", stops(), validFreshInput(), NOW);
        assertEquals(PendingStopRecoveryPolicy.Outcome.VALID_GENERIC_CONFIRMATION,
                decision.outcome);
        assertTrue(decision.canRestore());
        assertNotNull(decision.request);
        assertFalse(decision.request.alightCandidate);
        assertEquals(-1, decision.request.alightStopIndex);
        assertNull(decision.request.alightStopId);
        assertNull(decision.request.alightStopName);

        TrackingRecoveryStore.RecoveryState written = new TrackingRecoveryStore.RecoveryState();
        PendingStopRecoveryPolicy.writeToSnapshot(written, decision.request);
        assertTrue(written.stopConfirmationPending);
        assertFalse(written.pendingAlightCandidate);
        assertEquals(-1, written.pendingAlightStopIndex);
        assertNull(written.pendingAlightStopId);
        assertNull(written.pendingAlightStopName);
        assertEquals(REQUEST, written.pendingStopRequestMillis);
    }

    @Test
    public void freshVerifiedFixAtSameMappedIntermediateStop_restoresNamedConfirmation() {
        PendingStopRecoveryPolicy.Decision decision =
                PendingStopRecoveryPolicy.evaluateAfterFreshFix(
                        candidate(), "route_1", "route_1", stops(), validFreshInput(), NOW);

        assertEquals(PendingStopRecoveryPolicy.Outcome.VALID_ALIGHT_CANDIDATE,
                decision.outcome);
        assertTrue(decision.canRestore());
        assertNotNull(decision.request);
        assertEquals(2, decision.request.alightStopIndex);
        assertEquals("stop_c", decision.request.alightStopId);
        assertEquals("Stop C", decision.request.alightStopName);
        assertEquals(REQUEST, decision.request.requestMillis);
    }

    @Test
    public void freshFixAfterMovingAwayOrInadequateEvidence_clearsCandidateSafely() {
        StopAlightDecision.Input movedAway = validFreshInput();
        movedAway.matchedStopIndex = 3;
        movedAway.insideStopIndex = 3;
        movedAway.activeStopLogStopIndex = 3;
        assertDiscarded(
                PendingStopRecoveryPolicy.evaluateAfterFreshFix(
                        candidate(), "route_1", "route_1", stops(), movedAway, NOW),
                PendingStopRecoveryPolicy.ClearReason.EVIDENCE_INADEQUATE);

        StopAlightDecision.Input outsideRadius = validFreshInput();
        outsideRadius.distanceToMatchedStopMeters = 120.0;
        assertDiscarded(
                PendingStopRecoveryPolicy.evaluateAfterFreshFix(
                        candidate(), "route_1", "route_1", stops(), outsideRadius, NOW),
                PendingStopRecoveryPolicy.ClearReason.EVIDENCE_INADEQUATE);

        StopAlightDecision.Input moving = validFreshInput();
        moving.speedKmh = 22.0;
        assertDiscarded(
                PendingStopRecoveryPolicy.evaluateAfterFreshFix(
                        candidate(), "route_1", "route_1", stops(), moving, NOW),
                PendingStopRecoveryPolicy.ClearReason.EVIDENCE_INADEQUATE);

        StopAlightDecision.Input noHaltEvidence = validFreshInput();
        noHaltEvidence.analyzerState = TripState.MOVING;
        noHaltEvidence.currentHaltDurationSec = 0L;
        noHaltEvidence.stationaryWarningActive = false;
        noHaltEvidence.activeHaltReason = HaltReason.NONE;
        noHaltEvidence.lastObservedHaltAtStop = HaltReason.NONE;
        assertDiscarded(
                PendingStopRecoveryPolicy.evaluateAfterFreshFix(
                        candidate(), "route_1", "route_1", stops(), noHaltEvidence, NOW),
                PendingStopRecoveryPolicy.ClearReason.EVIDENCE_INADEQUATE);

        StopAlightDecision.Input poorAccuracy = validFreshInput();
        poorAccuracy.accuracyMeters = 250.0;
        assertDiscarded(
                PendingStopRecoveryPolicy.evaluateAfterFreshFix(
                        candidate(), "route_1", "route_1", stops(), poorAccuracy, NOW),
                PendingStopRecoveryPolicy.ClearReason.EVIDENCE_INADEQUATE);

        StopAlightDecision.Input gpsUnavailable = validFreshInput();
        gpsUnavailable.trackingQuality = TrackingQuality.GPS_UNAVAILABLE;
        assertDiscarded(
                PendingStopRecoveryPolicy.evaluateAfterFreshFix(
                        candidate(), "route_1", "route_1", stops(), gpsUnavailable, NOW),
                PendingStopRecoveryPolicy.ClearReason.EVIDENCE_INADEQUATE);

        StopAlightDecision.Input noActiveStopLog = validFreshInput();
        noActiveStopLog.activeStopLogStopIndex = -1;
        assertDiscarded(
                PendingStopRecoveryPolicy.evaluateAfterFreshFix(
                        candidate(), "route_1", "route_1", stops(), noActiveStopLog, NOW),
                PendingStopRecoveryPolicy.ClearReason.EVIDENCE_INADEQUATE);
    }

    @Test
    public void snapshotHelpers_roundTripPendingAndClearOnKeepTracking() {
        TrackingRecoveryStore.RecoveryState snapshot = snapshotWithCandidate();
        PendingStopRecoveryPolicy.PendingRequest request =
                PendingStopRecoveryPolicy.fromSnapshot(snapshot);
        assertNotNull(request);
        assertTrue(request.alightCandidate);
        assertEquals(2, request.alightStopIndex);
        assertEquals("stop_c", request.alightStopId);
        assertEquals("Stop C", request.alightStopName);
        assertEquals(REQUEST, request.requestMillis);

        TrackingRecoveryStore.RecoveryState roundTrip =
                new TrackingRecoveryStore.RecoveryState();
        PendingStopRecoveryPolicy.writeToSnapshot(roundTrip, request);
        assertTrue(roundTrip.stopConfirmationPending);
        assertTrue(roundTrip.pendingAlightCandidate);
        assertEquals(2, roundTrip.pendingAlightStopIndex);
        assertEquals("stop_c", roundTrip.pendingAlightStopId);
        assertEquals("Stop C", roundTrip.pendingAlightStopName);
        assertEquals(REQUEST, roundTrip.pendingStopRequestMillis);

        // Keep Tracking / cancel clears every pending field so the prompt cannot return.
        PendingStopRecoveryPolicy.writeToSnapshot(roundTrip, null);
        assertFalse(roundTrip.stopConfirmationPending);
        assertFalse(roundTrip.pendingAlightCandidate);
        assertEquals(-1, roundTrip.pendingAlightStopIndex);
        assertNull(roundTrip.pendingAlightStopId);
        assertNull(roundTrip.pendingAlightStopName);
        assertEquals(0L, roundTrip.pendingStopRequestMillis);
        assertNull(PendingStopRecoveryPolicy.fromSnapshot(roundTrip));
    }

    private static void assertDiscarded(
            PendingStopRecoveryPolicy.Decision decision,
            PendingStopRecoveryPolicy.ClearReason expectedReason) {
        assertEquals(PendingStopRecoveryPolicy.Outcome.DISCARDED, decision.outcome);
        assertEquals(expectedReason, decision.clearReason);
        assertFalse(decision.canRestore());
        assertTrue(decision.hasPendingRequest());
    }
}
