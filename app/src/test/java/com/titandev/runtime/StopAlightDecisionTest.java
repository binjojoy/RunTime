package com.titandev.runtime;

import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.StopAlightDecision;
import com.titandev.runtime.domain.TrackingQuality;
import com.titandev.runtime.domain.TripState;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StopAlightDecisionTest {

    private static StopAlightDecision.Input validInput() {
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

    @Test
    public void matchedIntermediateStopWithHealthyGpsAndHaltEvidenceConfirmsAlighting() {
        StopAlightDecision.Result result = StopAlightDecision.evaluate(validInput());
        assertTrue(result.confirmsAlighting());
        assertEquals(StopAlightDecision.Mode.CONFIRM_ALIGHTING, result.mode);
        assertEquals(2, result.stopIndex);
        assertEquals(StopAlightDecision.Reason.MATCHED_INTERMEDIATE_STOP, result.reason);
    }

    @Test
    public void poorOrMissingGpsNeverProposesNamedStop() {
        StopAlightDecision.Input poorAccuracy = validInput();
        poorAccuracy.accuracyMeters = 250.0;
        assertStopWithoutOnly(poorAccuracy, StopAlightDecision.Reason.POOR_ACCURACY);

        StopAlightDecision.Input nanAccuracy = validInput();
        nanAccuracy.accuracyMeters = Double.NaN;
        assertStopWithoutOnly(nanAccuracy, StopAlightDecision.Reason.POOR_ACCURACY);

        StopAlightDecision.Input gpsUnavailable = validInput();
        gpsUnavailable.gpsAvailable = false;
        assertStopWithoutOnly(gpsUnavailable, StopAlightDecision.Reason.GPS_UNAVAILABLE);

        StopAlightDecision.Input degradedQuality = validInput();
        degradedQuality.trackingQuality = TrackingQuality.GPS_UNAVAILABLE;
        assertStopWithoutOnly(degradedQuality, StopAlightDecision.Reason.GPS_UNAVAILABLE);

        StopAlightDecision.Input offRoute = validInput();
        offRoute.offRoute = true;
        assertStopWithoutOnly(offRoute, StopAlightDecision.Reason.OFF_ROUTE);
    }

    @Test
    public void unmatchedOrUnresolvedStopsNeverGetSubstituted() {
        StopAlightDecision.Input noMatch = validInput();
        noMatch.matchedStopIndex = -1;
        assertStopWithoutOnly(noMatch, StopAlightDecision.Reason.NO_MATCHED_STOP);

        StopAlightDecision.Input unmapped = validInput();
        unmapped.matchedStopHasCoordinates = false;
        assertStopWithoutOnly(unmapped, StopAlightDecision.Reason.STOP_NOT_MAPPED);

        StopAlightDecision.Input outsideRadius = validInput();
        outsideRadius.distanceToMatchedStopMeters = 120.0;
        assertStopWithoutOnly(outsideRadius, StopAlightDecision.Reason.NOT_WITHIN_STOP_RADIUS);

        StopAlightDecision.Input differentStop = validInput();
        differentStop.activeStopLogStopIndex = 1;
        assertStopWithoutOnly(differentStop, StopAlightDecision.Reason.NOT_AT_ACTIVE_STOP_LOG);

        StopAlightDecision.Input notInside = validInput();
        notInside.insideStopIndex = -1;
        assertStopWithoutOnly(notInside, StopAlightDecision.Reason.NOT_AT_ACTIVE_STOP_LOG);
    }

    @Test
    public void trafficHaltWithoutStopPresenceDoesNotProduceCandidate_stationaryAloneIsNotEnough() {
        StopAlightDecision.Input trafficButNotAtStopLog = validInput();
        trafficButNotAtStopLog.insideStopIndex = -1;
        trafficButNotAtStopLog.activeStopLogStopIndex = -1;
        trafficButNotAtStopLog.analyzerState = TripState.TRAFFIC_BLOCK;
        trafficButNotAtStopLog.activeHaltReason = HaltReason.TRAFFIC_BLOCK;
        trafficButNotAtStopLog.currentHaltDurationSec = 30L;
        assertStopWithoutOnly(trafficButNotAtStopLog,
                StopAlightDecision.Reason.NOT_AT_ACTIVE_STOP_LOG);

        StopAlightDecision.Input stationaryWithoutHalt = validInput();
        stationaryWithoutHalt.analyzerState = TripState.MOVING;
        stationaryWithoutHalt.currentHaltDurationSec = 0L;
        stationaryWithoutHalt.stationaryWarningActive = false;
        stationaryWithoutHalt.activeHaltReason = HaltReason.NONE;
        stationaryWithoutHalt.lastObservedHaltAtStop = HaltReason.NONE;
        assertStopWithoutOnly(stationaryWithoutHalt,
                StopAlightDecision.Reason.NO_STATIONARY_HALT_EVIDENCE);

        StopAlightDecision.Input stillMoving = validInput();
        stillMoving.speedKmh = 18.0;
        assertStopWithoutOnly(stillMoving,
                StopAlightDecision.Reason.NO_STATIONARY_HALT_EVIDENCE);
    }

    @Test
    public void destinationBoardingOriginAndBackwardProgressNeverConfirmAlighting() {
        StopAlightDecision.Input destination = validInput();
        destination.matchedStopIndex = 3;
        destination.insideStopIndex = 3;
        destination.activeStopLogStopIndex = 3;
        assertStopWithoutOnly(destination,
                StopAlightDecision.Reason.NOT_INTERMEDIATE_ROUTE_PROGRESS);

        StopAlightDecision.Input boardingStop = validInput();
        boardingStop.matchedStopIndex = 0;
        boardingStop.insideStopIndex = 0;
        boardingStop.activeStopLogStopIndex = 0;
        assertStopWithoutOnly(boardingStop,
                StopAlightDecision.Reason.NOT_INTERMEDIATE_ROUTE_PROGRESS);

        StopAlightDecision.Input behindBoarding = validInput();
        behindBoarding.boardingStopIndex = 2;
        assertStopWithoutOnly(behindBoarding,
                StopAlightDecision.Reason.NOT_INTERMEDIATE_ROUTE_PROGRESS);

        StopAlightDecision.Input alreadyPassed = validInput();
        alreadyPassed.lastReachedStopIndex = 3;
        assertStopWithoutOnly(alreadyPassed,
                StopAlightDecision.Reason.NOT_INTERMEDIATE_ROUTE_PROGRESS);
    }

    @Test
    public void pausedOrInactiveSessionNeverConfirmsAlighting() {
        StopAlightDecision.Input paused = validInput();
        paused.paused = true;
        assertStopWithoutOnly(paused, StopAlightDecision.Reason.PAUSED);

        StopAlightDecision.Input waiting = validInput();
        waiting.journeyStatus = JourneyStatus.WAITING_FOR_DEPARTURE;
        assertStopWithoutOnly(waiting, StopAlightDecision.Reason.NOT_ACTIVE);

        StopAlightDecision.Input inactive = validInput();
        inactive.sessionActive = false;
        assertStopWithoutOnly(inactive, StopAlightDecision.Reason.SESSION_UNAVAILABLE);

        StopAlightDecision.Input finalizing = validInput();
        finalizing.finalizing = true;
        assertStopWithoutOnly(finalizing, StopAlightDecision.Reason.FINALIZING);
    }

    private static void assertStopWithoutOnly(StopAlightDecision.Input input,
                                              StopAlightDecision.Reason expectedReason) {
        StopAlightDecision.Result result = StopAlightDecision.evaluate(input);
        assertFalse("Must not propose a named alighting stop", result.confirmsAlighting());
        assertEquals(StopAlightDecision.Mode.STOP_WITHOUT_ALIGHTING, result.mode);
        assertEquals(-1, result.stopIndex);
        assertEquals(expectedReason, result.reason);
    }
}
