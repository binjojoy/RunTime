package com.titandev.runtime;

import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyOutcome;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.TripAnalytics;
import com.titandev.runtime.domain.TripArrivalStatus;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TripAnalyticsTest {

    private static final long REQUESTED = 100_000L;
    private static final long OBSERVED_START = 160_000L;
    private static final long EXPECTED_ARRIVAL = 1_000_000L;
    private static final long ACTUAL_ARRIVAL = 1_000_000L;
    private static final long COMPLETION = 1_120_000L;

    private static TripEntity buildTrip(
            Long observedStart,
            Long expectedArrival,
            Long actualArrival,
            Long completion) {
        return new TripEntity(
                "route_1",
                null,
                Operator.PRIVATE,
                ServiceClass.FSLS,
                "stop_a",
                "stop_b",
                "stop_a",
                null,
                JourneyStatus.COMPLETED,
                REQUESTED,
                null,
                null,
                observedStart,
                null,
                completion,
                null,
                expectedArrival,
                null,
                actualArrival,
                null,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.75,
                3,
                500L,
                100L,
                80L,
                30.0,
                50.0,
                1_800L,
                false,
                false);
    }

    private static StopTimeLogEntity log(long tripId, long delayEstimateSec) {
        return new StopTimeLogEntity(
                tripId,
                "stop_a",
                0L,
                0L,
                null,
                null,
                null,
                100L,
                200L,
                10L,
                3L,
                delayEstimateSec,
                4L,
                5L,
                HaltReason.NONE,
                null,
                false,
                false,
                "OBSERVED",
                null,
                null,
                null);
    }

    @Test
    public void actualDurationComesFromChronologicalTimestampsNotSummedCounters() {
        TripEntity trip = buildTrip(OBSERVED_START, EXPECTED_ARRIVAL, ACTUAL_ARRIVAL, COMPLETION);
        trip.totalUnexpectedHaltSec = 30L;
        trip.totalSlowCongestionSec = 20L;
        TripAnalytics analytics = TripAnalytics.from(trip, Collections.<StopTimeLogEntity>emptyList());

        assertEquals(OBSERVED_START, analytics.startMillis);
        assertEquals(COMPLETION, analytics.endMillis);
        assertEquals(Long.valueOf(960L), analytics.actualDurationSec);
        assertEquals(Long.valueOf(840L), analytics.expectedDurationSec);
        assertEquals(500L, analytics.movingSec);
        assertEquals(100L, analytics.dwellSec);
        assertEquals(80L, analytics.confirmedTrafficDelaySec);
        assertEquals(30L, analytics.unexpectedHaltSec);
        assertEquals(20L, analytics.slowCongestionSec);
        // Duration must not be the 710-second sum of overlapping counters.
        assertTrue(analytics.actualDurationSec != 710L);
        assertEquals(710L, analytics.breakdownBarTotalSec());
        assertEquals(TripArrivalStatus.Kind.ON_TIME, analytics.arrival.kind);
    }

    @Test
    public void estimatedDelayIsSummedFromStopLogsAndUnavailableWithoutLogs() {
        TripEntity trip = buildTrip(OBSERVED_START, EXPECTED_ARRIVAL, ACTUAL_ARRIVAL, COMPLETION);
        TripAnalytics noLogs = TripAnalytics.from(trip, null);
        assertNull(noLogs.estimatedDelaySec);
        assertEquals(0, noLogs.stopLogCount);

        TripAnalytics emptyLogs = TripAnalytics.from(
                trip, Collections.<StopTimeLogEntity>emptyList());
        assertNull(emptyLogs.estimatedDelaySec);

        TripAnalytics withLogs = TripAnalytics.from(
                trip, Arrays.asList(log(trip.tripId, 15L), log(trip.tripId, 25L)));
        assertEquals(Long.valueOf(40L), withLogs.estimatedDelaySec);
        assertEquals(2, withLogs.stopLogCount);
        // Confirmed traffic remains a separate analyzer counter.
        assertEquals(80L, withLogs.confirmedTrafficDelaySec);
        // Actual duration is never derived from the estimated delay.
        assertEquals(Long.valueOf(960L), withLogs.actualDurationSec);
    }

    @Test
    public void unavailableTimestampsAndExpectedValuesStayUnavailable() {
        TripEntity incomplete = buildTrip(OBSERVED_START, EXPECTED_ARRIVAL, null, null);
        TripAnalytics analytics = TripAnalytics.from(incomplete, null);
        assertNull(analytics.actualDurationSec);
        assertFalse(analytics.hasActualDuration());
        assertTrue(analytics.hasExpectedDuration());
        assertEquals(Long.valueOf(840L), analytics.expectedDurationSec);
        assertTrue(analytics.arrival.isUnavailable());

        TripEntity invalidExpected = buildTrip(OBSERVED_START, OBSERVED_START, ACTUAL_ARRIVAL,
                COMPLETION);
        TripAnalytics invalidExpectedAnalytics = TripAnalytics.from(invalidExpected, null);
        assertNull(invalidExpectedAnalytics.expectedDurationSec);
        assertFalse(invalidExpectedAnalytics.hasExpectedDuration());
        assertTrue(invalidExpectedAnalytics.arrival.isUnavailable());
        assertEquals(Long.valueOf(960L), invalidExpectedAnalytics.actualDurationSec);

        TripAnalytics noTrip = TripAnalytics.from(null, null);
        assertEquals(0L, noTrip.startMillis);
        assertEquals(0L, noTrip.endMillis);
        assertNull(noTrip.actualDurationSec);
        assertNull(noTrip.expectedDurationSec);
        assertTrue(noTrip.arrival.isUnavailable());
        assertEquals(1L, noTrip.breakdownBarTotalSec());
    }

    @Test
    public void partialJourneyDoesNotUseFullRouteExpectedDuration() {
        TripEntity partial = buildPartialTrip();
        partial.actualArrivalMillis = null;
        TripAnalytics analytics = TripAnalytics.from(partial, Collections.emptyList());

        assertEquals(OBSERVED_START, analytics.startMillis);
        assertEquals(520_000L, analytics.endMillis);
        assertEquals(Long.valueOf(360L), analytics.actualDurationSec);
        assertNull(analytics.expectedDurationSec);
        assertFalse(analytics.hasExpectedDuration());
        assertTrue(analytics.arrival.isUnavailable());
        assertEquals(500L, analytics.movingSec);
        assertEquals(100L, analytics.dwellSec);

        // A destination log for the planned full route must not become the partial baseline.
        StopTimeLogEntity destinationLog = log(partial.tripId, 5L);
        destinationLog.stopId = "stop_b";
        destinationLog.predictedReachMillis = EXPECTED_ARRIVAL;
        TripAnalytics withDestinationLog = TripAnalytics.from(
                partial, Collections.singletonList(destinationLog));
        assertNull(withDestinationLog.expectedDurationSec);
        assertEquals(Long.valueOf(360L), withDestinationLog.actualDurationSec);
        assertEquals(1, withDestinationLog.stopLogCount);
    }

    @Test
    public void partialJourneyUsesValidatedAlightingStopBaselineWhenAvailable() {
        TripEntity partial = buildPartialTrip();
        partial.actualArrivalMillis = null;

        StopTimeLogEntity alightingLog = log(partial.tripId, 0L);
        alightingLog.stopId = "stop_mid";
        alightingLog.predictedReachMillis = 460_000L;
        TripAnalytics withBaseline = TripAnalytics.from(
                partial, Collections.singletonList(alightingLog));
        assertEquals(Long.valueOf(300L), withBaseline.expectedDurationSec);
        assertTrue(withBaseline.hasExpectedDuration());
        assertEquals(Long.valueOf(360L), withBaseline.actualDurationSec);

        // A baseline not after the trip start is invalid and stays unavailable.
        alightingLog.predictedReachMillis = OBSERVED_START;
        TripAnalytics invalidBaseline = TripAnalytics.from(
                partial, Collections.singletonList(alightingLog));
        assertNull(invalidBaseline.expectedDurationSec);
        assertEquals(Long.valueOf(360L), invalidBaseline.actualDurationSec);

        // A log from another trip is not trusted.
        alightingLog.predictedReachMillis = 460_000L;
        alightingLog.tripId = partial.tripId + 1L;
        TripAnalytics foreignLog = TripAnalytics.from(
                partial, Collections.singletonList(alightingLog));
        assertNull(foreignLog.expectedDurationSec);
    }

    private static TripEntity buildPartialTrip() {
        TripEntity trip = buildTrip(
                OBSERVED_START, EXPECTED_ARRIVAL, null, 520_000L);
        trip.tripId = 42L;
        trip.journeyOutcome = JourneyOutcome.ALIGHTED_EARLY;
        trip.alightingStopId = "stop_mid";
        trip.actualAlightingMillis = 520_000L;
        return trip;
    }

    @Test
    public void negativeCounterValuesAreClampedWithoutChangingChronologicalDuration() {
        TripEntity trip = buildTrip(OBSERVED_START, EXPECTED_ARRIVAL, ACTUAL_ARRIVAL, COMPLETION);
        trip.totalMovingSec = -50L;
        trip.totalStopDwellSec = -20L;
        trip.totalTrafficDelaySec = -10L;
        trip.totalUnexpectedHaltSec = -5L;
        trip.totalSlowCongestionSec = -3L;
        TripAnalytics analytics = TripAnalytics.from(
                trip, Arrays.asList(log(trip.tripId, -9L)));

        assertEquals(0L, analytics.movingSec);
        assertEquals(0L, analytics.dwellSec);
        assertEquals(0L, analytics.confirmedTrafficDelaySec);
        assertEquals(0L, analytics.unexpectedHaltSec);
        assertEquals(0L, analytics.slowCongestionSec);
        assertEquals(Long.valueOf(0L), analytics.estimatedDelaySec);
        assertEquals(Long.valueOf(960L), analytics.actualDurationSec);
        assertFalse(analytics.hasBreakdownCounters());
        assertEquals(1L, analytics.breakdownBarTotalSec());
    }
}
