package com.titandev.runtime;

import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.ScheduleEvidence;
import com.titandev.runtime.domain.ServiceClass;

import org.junit.Test;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ScheduleEvidenceTest {

    private static final ZoneId UTC = ZoneOffset.UTC;

    private static long timestamp(int hour, int minute) {
        return ZonedDateTime.of(2026, 3, 2, hour, minute, 0, 0, ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli();
    }

    private static ScheduleEvidence.TripObservation valid(String routeId, Long busId,
                                                          ServiceClass serviceClass,
                                                          int hour, int minute,
                                                          JourneyStatus status,
                                                          boolean manual, boolean synthetic) {
        long departure = timestamp(hour, minute);
        return new ScheduleEvidence.TripObservation(
                routeId,
                busId,
                serviceClass,
                status,
                departure,
                departure + 3_600_000L,
                manual,
                synthetic);
    }

    @Test
    public void validObservationRequiresCompletedObservedNonManualNonSyntheticTrip() {
        long departure = timestamp(8, 0);
        assertTrue(ScheduleEvidence.isValidObservation(new ScheduleEvidence.TripObservation(
                "r1", 1L, ServiceClass.ORD, JourneyStatus.COMPLETED,
                departure, departure + 1_000L, false, false)));
        assertFalse(ScheduleEvidence.isValidObservation(new ScheduleEvidence.TripObservation(
                "r1", 1L, ServiceClass.ORD, JourneyStatus.ACTIVE,
                departure, departure + 1_000L, false, false)));
        assertFalse(ScheduleEvidence.isValidObservation(new ScheduleEvidence.TripObservation(
                "r1", 1L, ServiceClass.ORD, JourneyStatus.COMPLETED,
                null, departure + 1_000L, false, false)));
        assertFalse(ScheduleEvidence.isValidObservation(new ScheduleEvidence.TripObservation(
                "r1", 1L, ServiceClass.ORD, JourneyStatus.COMPLETED,
                departure, departure, false, false)));
        assertFalse(ScheduleEvidence.isValidObservation(new ScheduleEvidence.TripObservation(
                "r1", 1L, ServiceClass.ORD, JourneyStatus.COMPLETED,
                departure, departure + 1_000L, true, false)));
        assertFalse(ScheduleEvidence.isValidObservation(new ScheduleEvidence.TripObservation(
                "r1", 1L, ServiceClass.ORD, JourneyStatus.COMPLETED,
                departure, departure + 1_000L, false, true)));
        assertFalse(ScheduleEvidence.isValidObservation(new ScheduleEvidence.TripObservation(
                "r1", 1L, null, JourneyStatus.COMPLETED,
                departure, departure + 1_000L, false, false)));
        assertFalse(ScheduleEvidence.isValidObservation(new ScheduleEvidence.TripObservation(
                "", 1L, ServiceClass.ORD, JourneyStatus.COMPLETED,
                departure, departure + 1_000L, false, false)));
    }

    @Test
    public void learnsBusPatternOnlyAfterMinimumEligibleObservations() {
        List<ScheduleEvidence.TripObservation> observations = new ArrayList<>(Arrays.asList(
                valid("r1", 10L, ServiceClass.ORD, 8, 0, JourneyStatus.COMPLETED, false, false),
                valid("r1", 10L, ServiceClass.ORD, 8, 2, JourneyStatus.COMPLETED, false, false),
                valid("r1", 10L, ServiceClass.ORD, 7, 58, JourneyStatus.COMPLETED, false, false),
                valid("r1", 10L, ServiceClass.ORD, 9, 0, JourneyStatus.COMPLETED, true, false),
                valid("r1", 10L, ServiceClass.ORD, 9, 30, JourneyStatus.COMPLETED, false, true),
                valid("r1", 10L, ServiceClass.ORD, 10, 0, JourneyStatus.ACTIVE, false, false),
                new ScheduleEvidence.TripObservation(
                        "r1", 10L, ServiceClass.ORD, JourneyStatus.COMPLETED,
                        null, timestamp(12, 0), false, false),
                valid("r1", 10L, ServiceClass.SF, 11, 0, JourneyStatus.COMPLETED, false, false),
                valid("r2", 10L, ServiceClass.ORD, 12, 0, JourneyStatus.COMPLETED, false, false)));

        ScheduleEvidence.BusScheduleState state = ScheduleEvidence.evaluateBus(
                "r1", 10L, ServiceClass.ORD, 8 * 60 + 15, observations, UTC);

        assertEquals(3, state.eligibleBusTripCount);
        assertEquals(3, state.eligibleRouteClassTripCount);
        assertEquals(Integer.valueOf(8 * 60), state.learnedBusTypicalMinuteOfDay);
        assertEquals(Integer.valueOf(8 * 60), state.learnedRouteTypicalMinuteOfDay);
        assertEquals(Integer.valueOf(8 * 60), state.learnedTypicalMinuteOfDay());
        assertEquals(Integer.valueOf(8 * 60), state.predictedNextDepartureMinuteOfDay);
        assertEquals(Integer.valueOf(8 * 60 + 15), state.userEnteredUsualDepartureMinuteOfDay);
        assertTrue(state.learnedFromBusHistory);
        assertTrue(state.hasUsualDeparture());
        assertTrue(state.hasLearnedPattern());
        assertTrue(state.hasPredictedDeparture());
        assertFalse(state.verifiedScheduleAvailable);
    }

    @Test
    public void fallsBackToRouteClassPatternWhenBusHistoryIsInsufficient() {
        List<ScheduleEvidence.TripObservation> observations = Arrays.asList(
                valid("r1", 1L, ServiceClass.SF, 8, 0, JourneyStatus.COMPLETED, false, false),
                valid("r1", 1L, ServiceClass.SF, 8, 4, JourneyStatus.COMPLETED, false, false),
                valid("r1", 2L, ServiceClass.SF, 8, 10, JourneyStatus.COMPLETED, false, false),
                valid("r1", 2L, ServiceClass.SF, 8, 14, JourneyStatus.COMPLETED, false, false));

        ScheduleEvidence.BusScheduleState state = ScheduleEvidence.evaluateBus(
                "r1", 1L, ServiceClass.SF, null, observations, UTC);

        assertEquals(4, state.eligibleRouteClassTripCount);
        assertEquals(2, state.eligibleBusTripCount);
        assertNull(state.learnedBusTypicalMinuteOfDay);
        assertNotNull(state.learnedRouteTypicalMinuteOfDay);
        assertEquals(Integer.valueOf(8 * 60 + 7), state.learnedTypicalMinuteOfDay());
        assertEquals(state.learnedRouteTypicalMinuteOfDay,
                state.predictedNextDepartureMinuteOfDay);
        assertFalse(state.learnedFromBusHistory);
        assertFalse(state.hasUsualDeparture());
    }

    @Test
    public void doesNotLearnFromTwoValidTripsOrIneligibleHistory() {
        List<ScheduleEvidence.TripObservation> observations = Arrays.asList(
                valid("r1", 1L, ServiceClass.ORD, 8, 0, JourneyStatus.COMPLETED, false, false),
                valid("r1", 1L, ServiceClass.ORD, 8, 5, JourneyStatus.COMPLETED, false, false),
                valid("r1", 1L, ServiceClass.ORD, 8, 10, JourneyStatus.COMPLETED, true, false),
                valid("r1", 1L, ServiceClass.ORD, 8, 15, JourneyStatus.COMPLETED, false, true));

        ScheduleEvidence.BusScheduleState state = ScheduleEvidence.evaluateBus(
                "r1", 1L, ServiceClass.ORD, null, observations, UTC);

        assertEquals(2, state.eligibleBusTripCount);
        assertEquals(2, state.eligibleRouteClassTripCount);
        assertFalse(state.hasLearnedPattern());
        assertFalse(state.hasPredictedDeparture());
        assertNull(state.learnedBusTypicalMinuteOfDay);
        assertNull(state.learnedRouteTypicalMinuteOfDay);
        assertNull(state.predictedNextDepartureMinuteOfDay);

        ScheduleEvidence.BusScheduleState noClass = ScheduleEvidence.evaluateBus(
                "r1", 1L, null, 480, observations, UTC);
        assertFalse(noClass.hasLearnedPattern());
        assertEquals(Integer.valueOf(480), noClass.userEnteredUsualDepartureMinuteOfDay);
    }

    @Test
    public void invalidUsualDepartureIsNotPresentedAsUserEnteredEvidence() {
        ScheduleEvidence.BusScheduleState negative = ScheduleEvidence.evaluateBus(
                "r1", 1L, ServiceClass.ORD, -1,
                Collections.emptyList(), UTC);
        ScheduleEvidence.BusScheduleState tooLate = ScheduleEvidence.evaluateBus(
                "r1", 1L, ServiceClass.ORD, 24 * 60,
                Collections.emptyList(), UTC);
        ScheduleEvidence.BusScheduleState valid = ScheduleEvidence.evaluateBus(
                "r1", 1L, ServiceClass.ORD, 23 * 60 + 59,
                Collections.emptyList(), UTC);

        assertNull(negative.userEnteredUsualDepartureMinuteOfDay);
        assertNull(tooLate.userEnteredUsualDepartureMinuteOfDay);
        assertEquals(Integer.valueOf(1439), valid.userEnteredUsualDepartureMinuteOfDay);
        assertFalse(valid.hasPredictedDeparture());
        assertFalse(valid.verifiedScheduleAvailable);
    }

    @Test
    public void circularMeanHandlesMidnightWrap() {
        assertEquals(Integer.valueOf(0),
                ScheduleEvidence.circularMeanMinute(Arrays.asList(1430, 0, 10)));
        assertEquals(Integer.valueOf(1439),
                ScheduleEvidence.circularMeanMinute(Arrays.asList(1439, 1439, 1439)));
        assertNull(ScheduleEvidence.circularMeanMinute(Collections.emptyList()));
    }

    @Test
    public void parsesAndFormatsMinuteOfDay() {
        assertEquals(Integer.valueOf(485), ScheduleEvidence.parseMinuteOfDay("8:05"));
        assertEquals(Integer.valueOf(20 * 60 + 5), ScheduleEvidence.parseMinuteOfDay("08:05 pm"));
        assertEquals(Integer.valueOf(0), ScheduleEvidence.parseMinuteOfDay("12:00 am"));
        assertEquals(Integer.valueOf(12 * 60), ScheduleEvidence.parseMinuteOfDay("12:00 pm"));
        assertNull(ScheduleEvidence.parseMinuteOfDay("24:00"));
        assertNull(ScheduleEvidence.parseMinuteOfDay("12:60"));
        assertNull(ScheduleEvidence.parseMinuteOfDay("not a time"));
        assertEquals("08:05", ScheduleEvidence.formatMinuteOfDay(485));
        assertEquals("00:00", ScheduleEvidence.formatMinuteOfDay(-5));
        assertEquals("23:59", ScheduleEvidence.formatMinuteOfDay(24 * 60));
    }
}
