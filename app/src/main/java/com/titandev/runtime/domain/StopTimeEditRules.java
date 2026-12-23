package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Pure-Java rules for manually correcting a recorded stop's reach/leave times, halt reason and
 * saved stop location.
 *
 * <p>Manual edits set {@code isManuallyEdited = true} and {@code timingSource = "MANUAL"} so they
 * are visibly distinct from GPS-observed and inferred timings and remain excluded from historical
 * ETA learning. Trip summary dwell time is adjusted by the dwell delta, and when the edited stop
 * is the trip destination the trip's actual arrival/completion timestamps and signed arrival
 * deviation are recalculated from the shared {@link TripArrivalStatus} rules.</p>
 */
public final class StopTimeEditRules {

    public static final String SOURCE_MANUAL = "MANUAL";
    public static final String COORDINATE_STATUS_MANUAL_ADJUSTED = "manual_adjusted";

    public enum Result {
        APPLIED,
        INVALID_REACH,
        INVALID_LEAVE,
        LEAVE_BEFORE_REACH,
        MISSING_TRIP_OR_LOG
    }

    private StopTimeEditRules() {
    }

    @NonNull
    public static Result apply(
            @Nullable TripEntity trip,
            @Nullable StopTimeLogEntity log,
            long actualReachMillis,
            long actualLeaveMillis,
            @Nullable HaltReason haltReason,
            boolean isDestinationStop) {
        if (trip == null || log == null) {
            return Result.MISSING_TRIP_OR_LOG;
        }
        if (actualReachMillis <= 0L) {
            return Result.INVALID_REACH;
        }
        if (actualLeaveMillis <= 0L) {
            return Result.INVALID_LEAVE;
        }
        if (actualLeaveMillis < actualReachMillis) {
            return Result.LEAVE_BEFORE_REACH;
        }

        long previousDwellSec = effectiveDwellSec(log);
        log.actualReachMillis = actualReachMillis;
        log.actualLeaveMillis = actualLeaveMillis;
        log.dwellSec = (actualLeaveMillis - actualReachMillis) / 1000L;
        if (haltReason != null) {
            log.haltReason = haltReason;
        }
        log.isManuallyEdited = true;
        log.isPassageInferred = false;
        log.timingSource = SOURCE_MANUAL;

        long dwellDelta = log.dwellSec - previousDwellSec;
        trip.totalStopDwellSec = Math.max(0L, trip.totalStopDwellSec + dwellDelta);

        if (isDestinationStop && !trip.isPartialJourney()) {
            trip.actualArrivalMillis = actualReachMillis;
            trip.actualCompletionMillis = actualLeaveMillis;
            trip.arrivalDeviationMinutes =
                    TripArrivalStatus.evaluate(trip).signedDeviationMinutesOrNull();
        }
        return Result.APPLIED;
    }

    public static long effectiveDwellSec(@Nullable StopTimeLogEntity log) {
        if (log == null) {
            return 0L;
        }
        if (log.dwellSec > 0L) {
            return log.dwellSec;
        }
        if (log.actualLeaveMillis > log.actualReachMillis && log.actualReachMillis > 0L) {
            return (log.actualLeaveMillis - log.actualReachMillis) / 1000L;
        }
        return 0L;
    }

    /**
     * Applies a user-selected real place to the saved stop row and records that the coordinate
     * came from a manual adjustment. Invalid or placeholder coordinates are rejected.
     */
    public static boolean applyLocationAdjustment(
            @Nullable StopEntity stop,
            double latitude,
            double longitude) {
        if (stop == null || !ManualStopPlacement.isValidCoordinate(latitude, longitude)) {
            return false;
        }
        stop.latitude = latitude;
        stop.longitude = longitude;
        stop.hasCoordinates = true;
        stop.coordinateStatus = COORDINATE_STATUS_MANUAL_ADJUSTED;
        return true;
    }

    /**
     * Replaces the local time-of-day of a timestamp while preserving its local calendar date.
     */
    public static long withLocalTimeOfDay(
            long baseMillis,
            int hourOfDay,
            int minute,
            @NonNull ZoneId zone) {
        int safeHour = Math.max(0, Math.min(23, hourOfDay));
        int safeMinute = Math.max(0, Math.min(59, minute));
        ZonedDateTime zoned = Instant.ofEpochMilli(Math.max(0L, baseMillis)).atZone(zone);
        return zoned
                .withHour(safeHour)
                .withMinute(safeMinute)
                .withSecond(0)
                .withNano(0)
                .toInstant()
                .toEpochMilli();
    }
}
