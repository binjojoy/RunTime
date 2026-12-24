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
 * ETA learning. Trip summary dwell time is adjusted by the dwell delta. On a normal trip, editing
 * the planned destination recalculates the trip's actual arrival/completion timestamps and signed
 * arrival deviation from the shared {@link TripArrivalStatus} rules. On a partial journey, editing
 * the actual alighting stop synchronizes the trip's alighting and completion timestamps while
 * leaving destination arrival and deviation unavailable; editing the planned destination never
 * fabricates a destination arrival.</p>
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

    /**
     * Which trip-level endpoint, if any, the edited stop log represents.
     *
     * <p>A normal destination-reached trip ends at its planned {@code endStopId}. A partial
     * ({@code ALIGHTED_EARLY}) journey ends at its actual {@code alightingStopId}; editing the
     * planned destination log of a partial journey must never fabricate a destination arrival.</p>
     */
    public enum EndpointRole {
        NONE,
        PLANNED_DESTINATION,
        PARTIAL_ALIGHTING
    }

    private StopTimeEditRules() {
    }

    /**
     * Legacy boolean entry point. {@code true} always means the planned destination of a normal
     * trip; partial-journey alighting endpoint edits must use
     * {@link #apply(TripEntity, StopTimeLogEntity, long, long, HaltReason, EndpointRole)}.
     */
    @NonNull
    public static Result apply(
            @Nullable TripEntity trip,
            @Nullable StopTimeLogEntity log,
            long actualReachMillis,
            long actualLeaveMillis,
            @Nullable HaltReason haltReason,
            boolean isDestinationStop) {
        return apply(trip, log, actualReachMillis, actualLeaveMillis, haltReason,
                isDestinationStop ? EndpointRole.PLANNED_DESTINATION : EndpointRole.NONE);
    }

    /**
     * Applies a manual stop-time edit and synchronizes the matching trip-level endpoint.
     *
     * <p>For a normal trip's planned destination, actual arrival is the edited reach time,
     * completion is the edited leave time, and arrival deviation is recalculated. For a partial
     * journey's actual alighting stop, the alighting and completion timestamps follow the same
     * reach/leave event semantics while destination arrival and its deviation remain unavailable.
     * Editing the planned destination of a partial journey (or any non-endpoint log) updates only
     * the log and trip dwell total.</p>
     */
    @NonNull
    public static Result apply(
            @Nullable TripEntity trip,
            @Nullable StopTimeLogEntity log,
            long actualReachMillis,
            long actualLeaveMillis,
            @Nullable HaltReason haltReason,
            @Nullable EndpointRole endpointRole) {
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

        if (endpointRole == EndpointRole.PLANNED_DESTINATION && !trip.isPartialJourney()) {
            trip.actualArrivalMillis = actualReachMillis;
            trip.actualCompletionMillis = actualLeaveMillis;
            trip.arrivalDeviationMinutes =
                    TripArrivalStatus.evaluate(trip).signedDeviationMinutesOrNull();
        } else if (endpointRole == EndpointRole.PARTIAL_ALIGHTING && trip.isPartialJourney()) {
            trip.actualAlightingMillis = actualReachMillis;
            trip.actualCompletionMillis = actualLeaveMillis;
            trip.actualArrivalMillis = null;
            trip.arrivalDeviationMinutes = null;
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
     * Legacy helper that mutates a global saved stop row. It is not used by historical trip log
     * corrections; use {@link #applyLogLocationCorrection(StopTimeLogEntity, double, double)}
     * for trip/log-scoped corrections so shared stop coordinates stay untouched.
     */
    @Deprecated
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
     * Applies a user-selected real place to a historical trip's stop log only. The shared
     * {@link StopEntity} registry row is never modified by a historical correction. Invalid or
     * placeholder coordinates are rejected.
     */
    public static boolean applyLogLocationCorrection(
            @Nullable StopTimeLogEntity log,
            double latitude,
            double longitude) {
        if (log == null || !ManualStopPlacement.isValidCoordinate(latitude, longitude)) {
            return false;
        }
        log.correctedLatitude = latitude;
        log.correctedLongitude = longitude;
        return true;
    }

    /**
     * True when this log carries a valid trip-scoped coordinate correction.
     */
    public static boolean hasLogLocationCorrection(@Nullable StopTimeLogEntity log) {
        return log != null
                && log.correctedLatitude != null
                && log.correctedLongitude != null
                && ManualStopPlacement.isValidCoordinate(
                        log.correctedLatitude, log.correctedLongitude);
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
