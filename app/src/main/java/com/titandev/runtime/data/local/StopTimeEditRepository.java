package com.titandev.runtime.data.local;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.StopTimeEditRules;

/**
 * Transactional persistence for a manual stop-time and stop-location correction.
 *
 * <p>The trip row and stop log are updated together inside one Room transaction so a failed
 * validation or write never leaves a partially edited journey. A location correction is stored
 * only on that trip's stop log and never mutates the shared {@link StopEntity} registry row.
 * Manual edits always record {@code isManuallyEdited = true} and {@code timingSource = "MANUAL"}
 * so they remain distinct from GPS-observed and inferred timings and are excluded from ETA
 * learning. Only a user-selected real place can adjust a stop coordinate; invalid coordinates
 * are rejected before writing.</p>
 */
public final class StopTimeEditRepository {

    public enum EditResult {
        APPLIED,
        MISSING_TRIP_OR_LOG,
        INVALID_REACH,
        INVALID_LEAVE,
        LEAVE_BEFORE_REACH,
        INVALID_LOCATION,
        FAILED
    }

    private StopTimeEditRepository() {
    }

    @NonNull
    public static EditResult applyEdit(
            @NonNull AppDatabase db,
            long tripId,
            long logId,
            long actualReachMillis,
            long actualLeaveMillis,
            @Nullable HaltReason haltReason,
            @Nullable Double selectedLatitude,
            @Nullable Double selectedLongitude) {
        if (tripId <= 0L || logId <= 0L) {
            return EditResult.MISSING_TRIP_OR_LOG;
        }
        final EditResult[] result = {EditResult.FAILED};
        try {
            db.runInTransaction(() -> {
                TripEntity trip = db.tripDao().getByIdSync(tripId);
                StopTimeLogEntity log = db.stopTimeLogDao().getByIdSync(logId);
                if (trip == null || log == null || log.tripId != tripId) {
                    result[0] = EditResult.MISSING_TRIP_OR_LOG;
                    return;
                }
                boolean hasLocationAdjustment = selectedLatitude != null
                        || selectedLongitude != null;
                if (hasLocationAdjustment) {
                    if (selectedLatitude == null || selectedLongitude == null
                            || !StopTimeEditRules.applyLogLocationCorrection(
                                    log, selectedLatitude, selectedLongitude)) {
                        result[0] = EditResult.INVALID_LOCATION;
                        return;
                    }
                }

                StopTimeEditRules.EndpointRole endpointRole;
                if (trip.isPartialJourney()) {
                    endpointRole = trip.alightingStopId != null
                            && trip.alightingStopId.equals(log.stopId)
                            ? StopTimeEditRules.EndpointRole.PARTIAL_ALIGHTING
                            : StopTimeEditRules.EndpointRole.NONE;
                } else {
                    endpointRole = trip.endStopId != null
                            && trip.endStopId.equals(log.stopId)
                            ? StopTimeEditRules.EndpointRole.PLANNED_DESTINATION
                            : StopTimeEditRules.EndpointRole.NONE;
                }
                StopTimeEditRules.Result rulesResult = StopTimeEditRules.apply(
                        trip,
                        log,
                        actualReachMillis,
                        actualLeaveMillis,
                        haltReason,
                        endpointRole);
                switch (rulesResult) {
                    case APPLIED:
                        break;
                    case INVALID_REACH:
                        result[0] = EditResult.INVALID_REACH;
                        return;
                    case INVALID_LEAVE:
                        result[0] = EditResult.INVALID_LEAVE;
                        return;
                    case LEAVE_BEFORE_REACH:
                        result[0] = EditResult.LEAVE_BEFORE_REACH;
                        return;
                    case MISSING_TRIP_OR_LOG:
                    default:
                        result[0] = EditResult.MISSING_TRIP_OR_LOG;
                        return;
                }

                db.stopTimeLogDao().update(log);
                db.tripDao().update(trip);
                result[0] = EditResult.APPLIED;
            });
            return result[0];
        } catch (RuntimeException e) {
            return EditResult.FAILED;
        }
    }

    /**
     * Loads the current stop label used by the edit sheet without exposing DAO details to callers.
     */
    @Nullable
    public static String loadStopDisplayName(
            @NonNull AppDatabase db,
            @NonNull StopTimeLogEntity log) {
        StopEntity stop = db.stopDao().getByIdSync(log.stopId);
        if (stop != null && stop.stopName != null && !stop.stopName.trim().isEmpty()) {
            return stop.stopName.trim();
        }
        if (log.stopNameSnapshot != null && !log.stopNameSnapshot.trim().isEmpty()) {
            return log.stopNameSnapshot.trim();
        }
        return log.stopId;
    }

    /**
     * Loads the stop row referenced by a log; null when the stop was removed locally.
     */
    @Nullable
    public static StopEntity loadStop(@NonNull AppDatabase db, @NonNull StopTimeLogEntity log) {
        return db.stopDao().getByIdSync(log.stopId);
    }
}
