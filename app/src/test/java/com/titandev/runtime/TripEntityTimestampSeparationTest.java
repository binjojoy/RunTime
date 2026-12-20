package com.titandev.runtime;

import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TripEntityTimestampSeparationTest {

    private static TripEntity buildTrip(
            JourneyStatus status,
            long requestedAt,
            Long standReached,
            Long actualBoarding,
            Long observedDeparture,
            Long inferredDeparture,
            Long actualCompletion,
            Long actualArrival) {
        return new TripEntity(
                "route_1",
                null,
                Operator.KSRTC,
                ServiceClass.ORD,
                "stop_a",
                "stop_d",
                "stop_a",
                actualBoarding != null ? "stop_b" : null,
                status,
                requestedAt,
                standReached,
                actualBoarding,
                observedDeparture,
                inferredDeparture,
                actualCompletion,
                requestedAt + 1_800_000L,
                requestedAt + 2_400_000L,
                requestedAt + 2_100_000L,
                actualArrival,
                null,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.5,
                2,
                100L,
                20L,
                5L,
                30.0,
                50.0,
                1_800L,
                false,
                false);
    }

    @Test
    public void displayStartPrefersObservedThenInferredThenActualBoardingThenStandThenRequest() {
        long req = 10_000L;
        long stand = 20_000L;
        long board = 30_000L;
        long observed = 40_000L;
        long inferred = 50_000L;

        TripEntity all = buildTrip(JourneyStatus.COMPLETED, req, stand, board, observed, inferred,
                100_000L, 100_000L);
        assertEquals(observed, all.getDisplayStartMillis());
        assertEquals(observed, all.getOriginDepartureReferenceMillis());

        TripEntity inferredOnly = buildTrip(JourneyStatus.COMPLETED, req, stand, board, null,
                inferred, 100_000L, 100_000L);
        assertEquals(inferred, inferredOnly.getDisplayStartMillis());
        assertEquals(inferred, inferredOnly.getOriginDepartureReferenceMillis());

        TripEntity boardingOnly = buildTrip(JourneyStatus.ACTIVE, req, stand, board, null, null,
                null, null);
        assertEquals(board, boardingOnly.getDisplayStartMillis());
        // Mid-journey active trip falls back to requested time for baseline reference.
        assertEquals(req, boardingOnly.getOriginDepartureReferenceMillis());

        TripEntity standOnly = buildTrip(JourneyStatus.WAITING_AT_ORIGIN, req, stand, null, null,
                null, null, null);
        assertEquals(stand, standOnly.getDisplayStartMillis());
        assertEquals(req, standOnly.getOriginDepartureReferenceMillis());

        TripEntity requestOnly = buildTrip(JourneyStatus.PENDING_LOCATION_VERIFICATION, req,
                null, null, null, null, null, null);
        assertEquals(req, requestOnly.getDisplayStartMillis());
        assertEquals(req, requestOnly.getOriginDepartureReferenceMillis());
    }

    @Test
    public void completionFieldsOnlyExistForCompletedJourneys() {
        long req = 10_000L;
        TripEntity completed = buildTrip(JourneyStatus.COMPLETED, req, 20_000L, 30_000L,
                30_000L, null, 90_000L, 95_000L);
        assertTrue(completed.isCompletedJourney());
        assertEquals(90_000L, completed.getCompletionTimeMillis());
        assertEquals(90_000L, completed.getEffectiveEndMillis());
        assertEquals(Long.valueOf(95_000L), completed.actualArrivalMillis);
        // Initial expected arrival was preserved separately from live and actual values.
        assertEquals(Long.valueOf(req + 2_400_000L), completed.initialExpectedArrivalMillis);
        assertEquals(Long.valueOf(req + 2_100_000L), completed.livePredictedArrivalMillis);

        TripEntity interrupted = buildTrip(JourneyStatus.INTERRUPTED, req, 20_000L, 30_000L,
                30_000L, null, null, null);
        assertFalse(interrupted.isCompletedJourney());
        assertEquals(0L, interrupted.getCompletionTimeMillis());
        assertEquals(0L, interrupted.getEffectiveEndMillis());
        assertNull(interrupted.actualCompletionMillis);
        assertNull(interrupted.actualArrivalMillis);

        TripEntity cancelled = buildTrip(JourneyStatus.CANCELLED, req, null, null, null, null,
                null, null);
        assertFalse(cancelled.isCompletedJourney());
        assertEquals(0L, cancelled.getEffectiveEndMillis());
    }
}
