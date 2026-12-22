package com.titandev.runtime;

import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.TripArrivalStatus;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TripArrivalStatusTest {

    private static final long START = 1_000_000L;
    private static final long EXPECTED = START + 600_000L;

    private static TripEntity buildTrip(
            long requestedAt,
            Long observedDeparture,
            Long expectedArrival,
            Long livePrediction,
            Long actualArrival,
            Long actualCompletion,
            long totalTrafficDelaySec) {
        return new TripEntity(
                "route_1",
                null,
                Operator.KSRTC,
                ServiceClass.ORD,
                "stop_a",
                "stop_b",
                "stop_a",
                null,
                JourneyStatus.COMPLETED,
                requestedAt,
                null,
                null,
                observedDeparture,
                null,
                actualCompletion,
                null,
                expectedArrival,
                livePrediction,
                actualArrival,
                null,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.8,
                2,
                100L,
                20L,
                totalTrafficDelaySec,
                30.0,
                50.0,
                1_800L,
                false,
                false);
    }

    @Test
    public void arrivalWithinSharedToleranceIsOnTime() {
        TripArrivalStatus exact = TripArrivalStatus.evaluate(EXPECTED, EXPECTED, START);
        assertTrue(exact.isOnTime());
        assertEquals(TripArrivalStatus.Kind.ON_TIME, exact.kind);
        assertEquals(0L, exact.deviationMinutes);
        assertEquals(Long.valueOf(0L), signedLong(exact));
        assertEquals("On time", exact.label());

        TripArrivalStatus lateBoundary = TripArrivalStatus.evaluate(
                EXPECTED + TripArrivalStatus.ON_TIME_TOLERANCE_MILLIS, EXPECTED, START);
        assertTrue(lateBoundary.isOnTime());
        assertEquals(TripArrivalStatus.ON_TIME_TOLERANCE_MILLIS, lateBoundary.deviationMillis);
        assertEquals(0L, lateBoundary.deviationMinutes);

        TripArrivalStatus earlyBoundary = TripArrivalStatus.evaluate(
                EXPECTED - TripArrivalStatus.ON_TIME_TOLERANCE_MILLIS, EXPECTED, START);
        assertTrue(earlyBoundary.isOnTime());
        assertEquals(-TripArrivalStatus.ON_TIME_TOLERANCE_MILLIS,
                earlyBoundary.deviationMillis);
    }

    @Test
    public void arrivalOutsideToleranceReportsWholeSignedMinutes() {
        TripArrivalStatus late = TripArrivalStatus.evaluate(
                EXPECTED + TripArrivalStatus.ON_TIME_TOLERANCE_MILLIS + 1L, EXPECTED, START);
        assertEquals(TripArrivalStatus.Kind.LATE, late.kind);
        assertTrue(late.isLate());
        assertEquals(1L, late.deviationMinutes);
        assertEquals(1L, late.signedDeviationMinutes);
        assertEquals(1, late.signedDeviationMinutesOrNull().intValue());
        assertEquals("Late by 1 min", late.label());

        TripArrivalStatus lateThree = TripArrivalStatus.evaluate(
                EXPECTED + 180_000L, EXPECTED, START);
        assertEquals(3L, lateThree.deviationMinutes);
        assertEquals("Late by 3 min", lateThree.label());

        TripArrivalStatus early = TripArrivalStatus.evaluate(
                EXPECTED - 120_001L, EXPECTED, START);
        assertEquals(TripArrivalStatus.Kind.EARLY, early.kind);
        assertTrue(early.isEarly());
        assertEquals(2L, early.deviationMinutes);
        assertEquals(-2L, early.signedDeviationMinutes);
        assertEquals(Integer.valueOf(-2), early.signedDeviationMinutesOrNull());
        assertEquals("Early by 2 min", early.label());
    }

    @Test
    public void missingOrInconsistentInputsAreUnavailableNeverOnTime() {
        assertUnavailable(TripArrivalStatus.evaluate(0L, EXPECTED, START));
        assertUnavailable(TripArrivalStatus.evaluate(EXPECTED, 0L, START));
        assertUnavailable(TripArrivalStatus.evaluate(EXPECTED, EXPECTED, 0L));
        assertUnavailable(TripArrivalStatus.evaluate(EXPECTED, START, START));
        assertUnavailable(TripArrivalStatus.evaluate(EXPECTED, START - 1L, START));
        assertUnavailable(TripArrivalStatus.evaluate(START, EXPECTED, START));
        assertUnavailable(TripArrivalStatus.evaluate(null));

        TripEntity missingArrival = buildTrip(START, START + 10_000L, EXPECTED, null,
                null, null, 0L);
        assertUnavailable(TripArrivalStatus.evaluate(missingArrival));

        TripEntity missingExpected = buildTrip(START, START + 10_000L, null, EXPECTED,
                EXPECTED, EXPECTED, 0L);
        assertUnavailable(TripArrivalStatus.evaluate(missingExpected));
    }

    @Test
    public void trafficDelayCounterNeverDeterminesArrivalStatus() {
        long actualArrival = EXPECTED + 20_000L;
        TripEntity onTimeWithTrafficCounter = buildTrip(
                START,
                START + 10_000L,
                EXPECTED,
                EXPECTED + 2_400_000L,
                actualArrival,
                actualArrival,
                900L);
        TripArrivalStatus status = TripArrivalStatus.evaluate(onTimeWithTrafficCounter);
        assertTrue(status.isOnTime());
        assertEquals(0L, status.signedDeviationMinutes);

        TripEntity lateWithoutTrafficCounter = buildTrip(
                START,
                START + 10_000L,
                EXPECTED,
                EXPECTED,
                EXPECTED + 240_000L,
                EXPECTED + 240_000L,
                0L);
        TripArrivalStatus lateStatus = TripArrivalStatus.evaluate(lateWithoutTrafficCounter);
        assertTrue(lateStatus.isLate());
        assertEquals(4, lateStatus.signedDeviationMinutesOrNull().intValue());
    }

    @Test
    public void tripEvaluationUsesDisplayStartAndFallsBackToCompletionWhenArrivalMissing() {
        long observedStart = START + 30_000L;
        TripEntity trip = buildTrip(
                START,
                observedStart,
                EXPECTED,
                null,
                null,
                EXPECTED + 61_000L,
                0L);
        TripArrivalStatus status = TripArrivalStatus.evaluate(trip);
        assertEquals(TripArrivalStatus.Kind.LATE, status.kind);
        assertEquals(1L, status.deviationMinutes);

        // Expected arrival before the resolved display start is unreliable, not on time.
        TripEntity expectedBeforeStart = buildTrip(
                START,
                START + 1_000_000L,
                EXPECTED,
                null,
                EXPECTED + 10_000L,
                EXPECTED + 10_000L,
                0L);
        assertUnavailable(TripArrivalStatus.evaluate(expectedBeforeStart));
    }

    private static Long signedLong(TripArrivalStatus status) {
        Integer signed = status.signedDeviationMinutesOrNull();
        return signed != null ? Long.valueOf(signed) : null;
    }

    private static void assertUnavailable(TripArrivalStatus status) {
        assertEquals(TripArrivalStatus.Kind.UNAVAILABLE, status.kind);
        assertTrue(status.isUnavailable());
        assertFalse(status.isOnTime());
        assertFalse(status.isOnTimeOrEarly());
        assertEquals(0L, status.deviationMinutes);
        assertNull(status.signedDeviationMinutesOrNull());
        assertEquals("Arrival status unavailable", status.label());
    }
}
