package com.titandev.runtime.domain;

import androidx.annotation.Nullable;

/**
 * Pure-Java validation for past stop observations used by {@link EtaPredictionEngine} learning.
 * Rejects incomplete, inconsistent, manually edited or synthetically flagged observations so
 * only coherent completed-trip timing evidence reaches the historical percentile model.
 */
public final class HistoricalObservationValidator {

    private HistoricalObservationValidator() {
    }

    /**
     * Converts a persisted stop log into a historical sample only when the timing evidence is
     * internally consistent. Returns {@code null} when the observation must be excluded.
     *
     * @param departureReferenceMillis resolved origin-departure reference for the trip (> 0)
     * @param completionMillis         actual trip completion timestamp (> departure)
     * @param actualReachMillis        observed reach timestamp for the stop
     * @param actualLeaveMillis        observed leave timestamp, or 0/negative when not observed
     * @param manuallyEdited           true when the stop log was manually altered
     */
    @Nullable
    public static EtaPredictionEngine.HistoricalStopSample toSample(
            @Nullable String stopId,
            long departureReferenceMillis,
            long completionMillis,
            long actualReachMillis,
            long actualLeaveMillis,
            @Nullable ServiceClass serviceClass,
            int dayOfWeek,
            int departureMinuteOfDay,
            boolean manuallyEdited) {
        return toSample(stopId, departureReferenceMillis, completionMillis,
                actualReachMillis, actualLeaveMillis, serviceClass, dayOfWeek,
                departureMinuteOfDay, manuallyEdited, false);
    }

    /**
     * Overload that also rejects inferred-passage logs so estimated stop times never feed
     * historical ETA learning as observed evidence.
     *
     * @param passageInferred true when the stop passage was inferred rather than observed
     */
    @Nullable
    public static EtaPredictionEngine.HistoricalStopSample toSample(
            @Nullable String stopId,
            long departureReferenceMillis,
            long completionMillis,
            long actualReachMillis,
            long actualLeaveMillis,
            @Nullable ServiceClass serviceClass,
            int dayOfWeek,
            int departureMinuteOfDay,
            boolean manuallyEdited,
            boolean passageInferred) {
        if (stopId == null || stopId.trim().isEmpty() || serviceClass == null
                || manuallyEdited || passageInferred) {
            return null;
        }
        if (dayOfWeek < 1 || dayOfWeek > 7
                || departureMinuteOfDay < 0 || departureMinuteOfDay >= 1440) {
            return null;
        }
        if (departureReferenceMillis <= 0L || completionMillis <= departureReferenceMillis) {
            return null;
        }
        if (actualReachMillis <= 0L
                || actualReachMillis < departureReferenceMillis
                || actualReachMillis > completionMillis) {
            return null;
        }
        long dwellSec = 0L;
        if (actualLeaveMillis > 0L) {
            if (actualLeaveMillis < actualReachMillis || actualLeaveMillis > completionMillis) {
                return null;
            }
            dwellSec = (actualLeaveMillis - actualReachMillis) / 1000L;
        }
        long elapsedSec = (actualReachMillis - departureReferenceMillis) / 1000L;
        return new EtaPredictionEngine.HistoricalStopSample(
                stopId,
                elapsedSec,
                dwellSec,
                serviceClass,
                dayOfWeek,
                departureMinuteOfDay);
    }
}
