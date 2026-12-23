package com.titandev.runtime.data.export;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.entity.TripTelemetrySampleEntity;
import com.titandev.runtime.data.local.model.StopTimeLogRow;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

/**
 * Writes one journey export to a user-chosen Storage Access Framework document URI.
 *
 * <p>All reads come from the local Room database and the only write is to the caller-provided
 * URI through {@link android.content.ContentResolver}. No network request or cloud upload is
 * performed. Must be invoked from a background executor.</p>
 */
public final class TripExportRepository {

    public enum ExportResult {
        SUCCESS,
        TRIP_MISSING,
        WRITE_FAILED
    }

    private TripExportRepository() {
    }

    @NonNull
    public static ExportResult exportTrip(
            @NonNull Context context,
            @NonNull AppDatabase db,
            long tripId,
            @NonNull TripExportFormat format,
            @Nullable Uri destinationUri) {
        if (tripId <= 0L) {
            return ExportResult.TRIP_MISSING;
        }
        if (destinationUri == null) {
            return ExportResult.WRITE_FAILED;
        }
        TripEntity trip = db.tripDao().getByIdSync(tripId);
        if (trip == null) {
            return ExportResult.TRIP_MISSING;
        }
        RouteEntity route = db.routeDao().getRouteByIdSync(trip.routeId);
        BusEntity bus = trip.busId != null ? db.busDao().getByIdSync(trip.busId) : null;
        StopEntity origin = db.stopDao().getByIdSync(trip.startStopId);
        StopEntity destination = db.stopDao().getByIdSync(trip.endStopId);
        StopEntity alighting = trip.alightingStopId != null
                ? db.stopDao().getByIdSync(trip.alightingStopId) : null;
        List<StopTimeLogRow> logs = db.stopTimeLogDao().getLogRowsForTripSync(tripId);
        List<TripTelemetrySampleEntity> samples =
                db.tripTelemetryDao().getSamplesForTripSync(tripId);

        byte[] payload;
        try {
            payload = TripExportFormatter.buildBytes(
                    format, trip, route, bus, origin, destination, alighting, logs, samples);
        } catch (RuntimeException e) {
            return ExportResult.WRITE_FAILED;
        }

        OutputStream output = null;
        try {
            output = context.getContentResolver().openOutputStream(destinationUri, "w");
            if (output == null) {
                return ExportResult.WRITE_FAILED;
            }
            output.write(payload);
            output.flush();
            return ExportResult.SUCCESS;
        } catch (IOException | SecurityException | IllegalArgumentException e) {
            return ExportResult.WRITE_FAILED;
        } finally {
            if (output != null) {
                try {
                    output.close();
                } catch (IOException ignored) {
                    // Best effort close after writing to the user-chosen document.
                }
            }
        }
    }

    @NonNull
    public static String buildSuggestedFileName(
            @NonNull TripEntity trip,
            @NonNull TripExportFormat format) {
        return TripExportFormatter.buildFileName(trip, format, System.currentTimeMillis());
    }

    /**
     * Convenience used by UI code that only needs the loaded trip snapshot for a file name.
     */
    @Nullable
    public static TripEntity loadTrip(@NonNull AppDatabase db, long tripId) {
        return db.tripDao().getByIdSync(tripId);
    }

    /**
     * Exposed for callers that need the sample list without duplicating DAO access.
     */
    @NonNull
    public static List<TripTelemetrySampleEntity> loadSamples(
            @NonNull AppDatabase db,
            long tripId) {
        return db.tripTelemetryDao().getSamplesForTripSync(tripId);
    }

    /**
     * Exposed for callers that need raw logs.
     */
    @NonNull
    public static List<StopTimeLogEntity> loadLogs(@NonNull AppDatabase db, long tripId) {
        return db.stopTimeLogDao().getLogsForTripSync(tripId);
    }
}
