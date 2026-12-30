package com.titandev.runtime.ui.history;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.model.TripHistoryRow;
import com.titandev.runtime.domain.TripArrivalStatus;

/**
 * Shared filter semantics for Journey history and its header summary.
 *
 * <p>An "On time" count covers arrivals that were on time or early, matching the design's
 * "N trips · X on time · Y delayed" summary where an early arrival counts as on time. Delayed
 * counts only genuinely late arrivals. Partial journeys and journeys without a trustworthy
 * expected arrival are never counted as on time or delayed.</p>
 */
public final class HistoryFilter {

    public enum Mode {
        ALL,
        ON_TIME,
        DELAYED
    }

    private HistoryFilter() {
    }

    public static boolean countsAsOnTime(@Nullable TripEntity trip) {
        return TripArrivalStatus.evaluate(trip).isOnTimeOrEarly();
    }

    public static boolean countsAsDelayed(@Nullable TripEntity trip) {
        return TripArrivalStatus.evaluate(trip).isLate();
    }

    public static boolean matches(@Nullable TripHistoryRow row, @NonNull Mode mode) {
        if (row == null || row.trip == null) {
            return false;
        }
        TripEntity trip = row.trip;
        switch (mode) {
            case ON_TIME:
                return countsAsOnTime(trip);
            case DELAYED:
                return countsAsDelayed(trip);
            case ALL:
            default:
                return true;
        }
    }
}
