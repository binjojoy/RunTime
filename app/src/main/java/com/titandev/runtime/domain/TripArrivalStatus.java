package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.TripEntity;

/**
 * Single source of truth for comparing a trip's actual arrival with its original expected arrival.
 *
 * <p><strong>Arrival tolerance:</strong> an arrival within {@link #ON_TIME_TOLERANCE_MILLIS}
 * (60 seconds) of the original service-class expected arrival is classified as on time. A later
 * actual arrival is late and an earlier actual arrival is early, reported in whole minutes
 * (rounded to the nearest minute with a minimum of one whole minute once outside tolerance).
 * The comparison always uses the preserved {@code initialExpectedArrivalMillis}, never a live
 * prediction, and never infers lateness from traffic-delay counters.</p>
 *
 * <p><strong>Reliability:</strong> missing or unreliable inputs (no actual arrival, no expected
 * arrival, a non-positive start reference, or an expected/actual arrival that is not after the
 * trip's start reference) produce {@link Kind#UNAVAILABLE}. An unavailable result is never
 * treated or displayed as on time.</p>
 */
public final class TripArrivalStatus {

    /** One shared tolerance: arrivals within +/- one minute of expected are on time. */
    public static final long ON_TIME_TOLERANCE_MILLIS = 60_000L;

    public enum Kind {
        ON_TIME,
        LATE,
        EARLY,
        UNAVAILABLE
    }

    @NonNull
    public final Kind kind;

    /**
     * Signed actual-minus-expected arrival difference in milliseconds, or 0 when unavailable.
     */
    public final long deviationMillis;

    /**
     * Absolute whole-minute difference shown for late/early arrivals; 0 for on time/unavailable.
     */
    public final long deviationMinutes;

    /**
     * Signed whole-minute difference: positive late, negative early, 0 on time/unavailable.
     */
    public final long signedDeviationMinutes;

    private TripArrivalStatus(
            @NonNull Kind kind,
            long deviationMillis,
            long deviationMinutes,
            long signedDeviationMinutes) {
        this.kind = kind;
        this.deviationMillis = deviationMillis;
        this.deviationMinutes = deviationMinutes;
        this.signedDeviationMinutes = signedDeviationMinutes;
    }

    @NonNull
    public static TripArrivalStatus evaluate(@Nullable TripEntity trip) {
        if (trip == null) {
            return unavailable();
        }
        if (trip.getEffectiveOutcome() == JourneyOutcome.ALIGHTED_EARLY) {
            return unavailable();
        }
        long actualArrival = trip.actualArrivalMillis != null && trip.actualArrivalMillis > 0L
                ? trip.actualArrivalMillis
                : (trip.actualCompletionMillis != null && trip.actualCompletionMillis > 0L
                        ? trip.actualCompletionMillis : 0L);
        long expectedArrival = trip.initialExpectedArrivalMillis != null
                ? trip.initialExpectedArrivalMillis : 0L;
        return evaluate(actualArrival, expectedArrival, trip.getDisplayStartMillis());
    }

    /**
     * Evaluates arrival against the preserved expected arrival using the start reference
     * (observed/inferred departure or fallback request time) for reliability checks.
     */
    @NonNull
    public static TripArrivalStatus evaluate(
            long actualArrivalMillis,
            long expectedArrivalMillis,
            long startReferenceMillis) {
        if (actualArrivalMillis <= 0L
                || expectedArrivalMillis <= 0L
                || startReferenceMillis <= 0L
                || expectedArrivalMillis <= startReferenceMillis
                || actualArrivalMillis <= startReferenceMillis) {
            return unavailable();
        }
        long deltaMillis = actualArrivalMillis - expectedArrivalMillis;
        if (Math.abs(deltaMillis) <= ON_TIME_TOLERANCE_MILLIS) {
            return new TripArrivalStatus(Kind.ON_TIME, deltaMillis, 0L, 0L);
        }
        long minutes = Math.max(1L, Math.round(Math.abs(deltaMillis) / 60_000.0));
        if (deltaMillis > 0L) {
            return new TripArrivalStatus(Kind.LATE, deltaMillis, minutes, minutes);
        }
        return new TripArrivalStatus(Kind.EARLY, deltaMillis, minutes, -minutes);
    }

    @NonNull
    private static TripArrivalStatus unavailable() {
        return new TripArrivalStatus(Kind.UNAVAILABLE, 0L, 0L, 0L);
    }

    public boolean isOnTime() {
        return kind == Kind.ON_TIME;
    }

    public boolean isLate() {
        return kind == Kind.LATE;
    }

    public boolean isEarly() {
        return kind == Kind.EARLY;
    }

    public boolean isUnavailable() {
        return kind == Kind.UNAVAILABLE;
    }

    public boolean isOnTimeOrEarly() {
        return kind == Kind.ON_TIME || kind == Kind.EARLY;
    }

    /**
     * Signed deviation minutes for persistence in {@code TripEntity.arrivalDeviationMinutes};
     * null when status is unavailable. On-time arrivals store 0.
     */
    @Nullable
    public Integer signedDeviationMinutesOrNull() {
        if (kind == Kind.UNAVAILABLE) {
            return null;
        }
        return (int) signedDeviationMinutes;
    }

    /**
     * Plain sentence-case English label matching the shared status contract.
     */
    @NonNull
    public String label() {
        switch (kind) {
            case ON_TIME:
                return "On time";
            case LATE:
                return "Late by " + deviationMinutes + " min";
            case EARLY:
                return "Early by " + deviationMinutes + " min";
            case UNAVAILABLE:
            default:
                return "Arrival status unavailable";
        }
    }
}
