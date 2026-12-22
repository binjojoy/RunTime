package com.titandev.runtime.data.local;

import androidx.annotation.NonNull;

import com.titandev.runtime.data.local.entity.TripEntity;

/**
 * Transactional local journey history maintenance.
 *
 * <p>Deleting a journey removes only that trip's row, stop time logs and sampled telemetry.
 * Saved routes, stops, buses and {@code bus_routes} associations are never modified. Any
 * confirmed journey suggestion pointing at the deleted trip keeps its local suggestion record
 * but has its {@code confirmedTripId} cleared so no dangling reference remains. Missing trips are
 * handled idempotently while still cleaning up any orphaned child rows for the same trip ID.</p>
 */
public final class TripHistoryRepository {

    public enum DeleteResult {
        DELETED,
        ALREADY_MISSING,
        FAILED
    }

    private TripHistoryRepository() {
    }

    @NonNull
    public static DeleteResult deleteTrip(@NonNull AppDatabase db, long tripId) {
        if (tripId <= 0L) {
            return DeleteResult.ALREADY_MISSING;
        }
        try {
            final DeleteResult[] result = {DeleteResult.FAILED};
            db.runInTransaction(() -> {
                TripEntity existing = db.tripDao().getByIdSync(tripId);
                db.stopTimeLogDao().deleteLogsForTrip(tripId);
                db.tripTelemetryDao().deleteSamplesForTrip(tripId);
                db.journeySuggestionDao().clearConfirmedTripReference(tripId);
                int deletedRows = db.tripDao().deleteById(tripId);
                if (existing == null && deletedRows <= 0) {
                    result[0] = DeleteResult.ALREADY_MISSING;
                } else {
                    result[0] = DeleteResult.DELETED;
                }
            });
            return result[0];
        } catch (RuntimeException e) {
            return DeleteResult.FAILED;
        }
    }
}
