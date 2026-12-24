package com.titandev.runtime;

import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyOutcome;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopTimeEditRules;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.domain.TripAnalytics;
import com.titandev.runtime.domain.TripArrivalStatus;

import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class StopTimeEditRulesTest {

    private static final long START = 100_000L;
    private static final long EXPECTED_ARRIVAL = 500_000L;

    private static TripEntity buildTrip() {
        return new TripEntity(
                "route_1",
                null,
                Operator.KSRTC,
                ServiceClass.LS,
                "stop_a",
                "stop_dest",
                "stop_a",
                null,
                JourneyStatus.COMPLETED,
                START,
                null,
                null,
                null,
                null,
                EXPECTED_ARRIVAL,
                null,
                EXPECTED_ARRIVAL,
                null,
                EXPECTED_ARRIVAL,
                null,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.75,
                2,
                100L,
                10L,
                0L,
                30.0,
                45.0,
                1_200L,
                false,
                false);
    }

    private static StopTimeLogEntity buildLog(
            String stopId,
            long reach,
            long leave,
            long dwellSec,
            HaltReason haltReason,
            boolean inferred,
            String timingSource) {
        return new StopTimeLogEntity(
                1L,
                stopId,
                0L,
                0L,
                null,
                null,
                null,
                reach,
                leave,
                10L,
                0L,
                0L,
                0L,
                dwellSec,
                haltReason,
                null,
                false,
                inferred,
                timingSource,
                "Stop",
                null,
                StopType.STAND.name());
    }

    @Test
    public void manualEditMarksProvenanceAndUpdatesTripDwellDelta() {
        TripEntity trip = buildTrip();
        trip.totalStopDwellSec = 25L;
        StopTimeLogEntity log = buildLog("stop_mid", 10_000L, 14_000L, 4L,
                HaltReason.BOARDING_DWELL, true, "INFERRED_PASSAGE");

        StopTimeEditRules.Result result = StopTimeEditRules.apply(
                trip, log, 12_000L, 19_000L, HaltReason.TRAFFIC_BLOCK, false);

        assertEquals(StopTimeEditRules.Result.APPLIED, result);
        assertEquals(12_000L, log.actualReachMillis);
        assertEquals(19_000L, log.actualLeaveMillis);
        assertEquals(7L, log.dwellSec);
        assertEquals(HaltReason.TRAFFIC_BLOCK, log.haltReason);
        assertTrue(log.isManuallyEdited);
        assertFalse(log.isPassageInferred);
        assertEquals(StopTimeEditRules.SOURCE_MANUAL, log.timingSource);
        assertEquals(28L, trip.totalStopDwellSec);
        // Non-destination edits leave recorded arrival/completion untouched.
        assertEquals(Long.valueOf(EXPECTED_ARRIVAL), trip.actualArrivalMillis);
        assertEquals(Long.valueOf(EXPECTED_ARRIVAL), trip.actualCompletionMillis);
    }

    @Test
    public void partialJourneyDestinationEditNeverFabricatesDestinationArrival() {
        TripEntity trip = buildTrip();
        long alighting = EXPECTED_ARRIVAL - 100_000L;
        trip.journeyOutcome = JourneyOutcome.ALIGHTED_EARLY;
        trip.alightingStopId = "stop_mid";
        trip.actualAlightingMillis = alighting;
        trip.actualCompletionMillis = alighting;
        trip.actualArrivalMillis = null;
        trip.arrivalDeviationMinutes = null;
        StopTimeLogEntity log = buildLog("stop_dest", 10_000L, 14_000L, 4L,
                HaltReason.NONE, false, "OBSERVED");

        StopTimeEditRules.Result result = StopTimeEditRules.apply(
                trip, log, 200_000L, 230_000L, null, true);

        assertEquals(StopTimeEditRules.Result.APPLIED, result);
        assertNull(trip.actualArrivalMillis);
        assertEquals(Long.valueOf(alighting), trip.actualAlightingMillis);
        assertEquals(Long.valueOf(alighting), trip.actualCompletionMillis);
        assertNull(trip.arrivalDeviationMinutes);
        assertNull(TripArrivalStatus.evaluate(trip).signedDeviationMinutesOrNull());
    }

    @Test
    public void partialJourneyAlightingEditUpdatesAlightingAndCompletionWithoutArrival() {
        TripEntity trip = buildTrip();
        trip.tripId = 1L;
        long initialAlighting = EXPECTED_ARRIVAL - 100_000L;
        trip.journeyOutcome = JourneyOutcome.ALIGHTED_EARLY;
        trip.alightingStopId = "stop_mid";
        trip.actualAlightingMillis = initialAlighting;
        trip.actualCompletionMillis = initialAlighting;
        trip.actualArrivalMillis = null;
        trip.arrivalDeviationMinutes = null;
        trip.totalStopDwellSec = 25L;
        StopTimeLogEntity log = buildLog("stop_mid", 300_000L, 314_000L, 14L,
                HaltReason.BOARDING_DWELL, false, "OBSERVED");
        log.predictedReachMillis = 300_000L;

        long newReach = 250_000L;
        long newLeave = 270_000L;
        StopTimeEditRules.Result result = StopTimeEditRules.apply(
                trip, log, newReach, newLeave, HaltReason.NONE,
                StopTimeEditRules.EndpointRole.PARTIAL_ALIGHTING);

        assertEquals(StopTimeEditRules.Result.APPLIED, result);
        assertEquals(newReach, log.actualReachMillis);
        assertEquals(newLeave, log.actualLeaveMillis);
        assertEquals(20L, log.dwellSec);
        assertTrue(log.isManuallyEdited);
        assertEquals(StopTimeEditRules.SOURCE_MANUAL, log.timingSource);
        assertEquals(31L, trip.totalStopDwellSec);
        assertEquals(Long.valueOf(newReach), trip.actualAlightingMillis);
        assertEquals(Long.valueOf(newLeave), trip.actualCompletionMillis);
        assertNull(trip.actualArrivalMillis);
        assertNull(trip.arrivalDeviationMinutes);
        assertNull(TripArrivalStatus.evaluate(trip).signedDeviationMinutesOrNull());

        TripAnalytics analytics = TripAnalytics.from(trip, Collections.singletonList(log));
        assertEquals(Long.valueOf((newLeave - START) / 1000L), analytics.actualDurationSec);
        assertEquals(Long.valueOf((300_000L - START) / 1000L), analytics.expectedDurationSec);
        assertEquals(TripArrivalStatus.Kind.UNAVAILABLE, analytics.arrival.kind);
    }

    @Test
    public void destinationEditRecalculatesArrivalCompletionAndDeviation() {
        TripEntity trip = buildTrip();
        trip.totalStopDwellSec = 10L;
        StopTimeLogEntity log = buildLog("stop_dest", 490_000L, 500_000L, 10L,
                HaltReason.NONE, false, "OBSERVED");

        long lateReach = EXPECTED_ARRIVAL + TripArrivalStatus.ON_TIME_TOLERANCE_MILLIS + 1L;
        long lateLeave = lateReach + 15_000L;
        StopTimeEditRules.Result result = StopTimeEditRules.apply(
                trip, log, lateReach, lateLeave, HaltReason.UNEXPECTED_HALT, true);

        assertEquals(StopTimeEditRules.Result.APPLIED, result);
        assertEquals(Long.valueOf(lateReach), trip.actualArrivalMillis);
        assertEquals(Long.valueOf(lateLeave), trip.actualCompletionMillis);
        assertEquals(Integer.valueOf(1), trip.arrivalDeviationMinutes);
        assertEquals(15L, log.dwellSec);
        assertEquals(15L, trip.totalStopDwellSec);
        assertTrue(TripArrivalStatus.evaluate(trip).isLate());

        // An earlier destination correction flips the status to on time with zero deviation.
        long onTimeReach = EXPECTED_ARRIVAL + 30_000L;
        long onTimeLeave = onTimeReach + 5_000L;
        assertEquals(StopTimeEditRules.Result.APPLIED, StopTimeEditRules.apply(
                trip, log, onTimeReach, onTimeLeave, null, true));
        assertEquals(Integer.valueOf(0), trip.arrivalDeviationMinutes);
        assertTrue(TripArrivalStatus.evaluate(trip).isOnTime());
        assertEquals(5L, trip.totalStopDwellSec);
    }

    @Test
    public void invalidTimesAreRejectedWithoutMutatingLogOrTrip() {
        TripEntity trip = buildTrip();
        trip.totalStopDwellSec = 7L;
        StopTimeLogEntity log = buildLog("stop_mid", 1_000L, 5_000L, 4L,
                HaltReason.NONE, true, "INFERRED_PASSAGE");

        assertEquals(StopTimeEditRules.Result.INVALID_REACH,
                StopTimeEditRules.apply(trip, log, 0L, 5_000L, null, false));
        assertEquals(StopTimeEditRules.Result.INVALID_LEAVE,
                StopTimeEditRules.apply(trip, log, 1_000L, 0L, null, false));
        assertEquals(StopTimeEditRules.Result.LEAVE_BEFORE_REACH,
                StopTimeEditRules.apply(trip, log, 5_000L, 4_999L, null, false));
        assertEquals(StopTimeEditRules.Result.MISSING_TRIP_OR_LOG,
                StopTimeEditRules.apply(null, log, 1_000L, 5_000L, null, false));
        assertEquals(StopTimeEditRules.Result.MISSING_TRIP_OR_LOG,
                StopTimeEditRules.apply(trip, null, 1_000L, 5_000L, null, false));

        assertEquals(1_000L, log.actualReachMillis);
        assertEquals(5_000L, log.actualLeaveMillis);
        assertEquals(4L, log.dwellSec);
        assertFalse(log.isManuallyEdited);
        assertTrue(log.isPassageInferred);
        assertEquals("INFERRED_PASSAGE", log.timingSource);
        assertEquals(7L, trip.totalStopDwellSec);
    }

    @Test
    public void locationAdjustmentRequiresRealCoordinatesAndRecordsManualStatus() {
        StopEntity stop = new StopEntity(
                "stop_1", "Stand", null, StopType.STAND, true,
                0.0, 0.0, 30, null, "seed", false, "unresolved");

        assertFalse(StopTimeEditRules.applyLocationAdjustment(null, 10.0, 76.2));
        assertFalse(StopTimeEditRules.applyLocationAdjustment(stop, 0.0, 0.0));
        assertFalse(StopTimeEditRules.applyLocationAdjustment(stop, Double.NaN, 76.2));
        assertFalse(StopTimeEditRules.applyLocationAdjustment(stop, 91.0, 76.2));
        assertFalse(StopTimeEditRules.applyLocationAdjustment(stop, 10.0, 181.0));
        assertFalse(stop.hasCoordinates);
        assertEquals("unresolved", stop.coordinateStatus);

        assertTrue(StopTimeEditRules.applyLocationAdjustment(stop, 10.1234, 76.1234));
        assertEquals(10.1234, stop.latitude, 1e-9);
        assertEquals(76.1234, stop.longitude, 1e-9);
        assertTrue(stop.hasCoordinates);
        assertEquals(StopTimeEditRules.COORDINATE_STATUS_MANUAL_ADJUSTED, stop.coordinateStatus);
    }

    @Test
    public void logLocationCorrectionRequiresRealCoordinatesAndStaysLogScoped() {
        StopTimeLogEntity log = buildLog("stop_1", 10_000L, 14_000L, 4L,
                HaltReason.NONE, false, "OBSERVED");

        assertFalse(StopTimeEditRules.hasLogLocationCorrection(null));
        assertFalse(StopTimeEditRules.hasLogLocationCorrection(log));
        assertFalse(StopTimeEditRules.applyLogLocationCorrection(null, 10.0, 76.2));
        assertFalse(StopTimeEditRules.applyLogLocationCorrection(log, 0.0, 0.0));
        assertFalse(StopTimeEditRules.applyLogLocationCorrection(log, Double.NaN, 76.2));
        assertFalse(StopTimeEditRules.applyLogLocationCorrection(log, 91.0, 76.2));
        assertFalse(StopTimeEditRules.applyLogLocationCorrection(log, 10.0, 181.0));
        assertNull(log.correctedLatitude);
        assertNull(log.correctedLongitude);

        assertTrue(StopTimeEditRules.applyLogLocationCorrection(log, 10.1234, 76.1234));
        assertTrue(StopTimeEditRules.hasLogLocationCorrection(log));
        assertEquals(Double.valueOf(10.1234), log.correctedLatitude);
        assertEquals(Double.valueOf(76.1234), log.correctedLongitude);
        // The log timing/provenance fields are untouched by a coordinate-only change.
        assertEquals(10_000L, log.actualReachMillis);
        assertEquals("OBSERVED", log.timingSource);
        assertFalse(log.isManuallyEdited);
    }

    @Test
    public void timeOfDayReplacementPreservesLocalCalendarDateAndClampsInputs() {
        ZoneId zone = ZoneId.of("Asia/Kolkata");
        LocalDate date = LocalDate.of(2026, 12, 22);
        ZonedDateTime base = date.atTime(8, 15, 30, 123_000_000).atZone(zone);
        long updated = StopTimeEditRules.withLocalTimeOfDay(
                base.toInstant().toEpochMilli(), 25, -5, zone);
        ZonedDateTime parsed = java.time.Instant.ofEpochMilli(updated).atZone(zone);
        assertEquals(date, parsed.toLocalDate());
        assertEquals(23, parsed.getHour());
        assertEquals(0, parsed.getMinute());
        assertEquals(0, parsed.getSecond());
        assertEquals(0, parsed.getNano());
    }
}
