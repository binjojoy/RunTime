package com.titandev.runtime.ui.home;

/**
 * Pure-Java Home location row policy. Home's location feature is only an optional
 * foreground-only "current area" label: it never gates schedules, never uses stale last-known
 * fixes, and validates every one-shot fix against freshness, coordinate and accuracy rules.
 */
public final class HomeLocationPolicy {

    /** A one-shot Home fix is considered current only for this short window. */
    public static final long MAX_FIX_AGE_MILLIS = 120_000L;
    /** Tolerated clock skew for fixes timestamped slightly in the future. */
    public static final long MAX_FUTURE_SKEW_MILLIS = 30_000L;
    /** Maximum accuracy accepted when precise location permission is granted. */
    public static final double MAX_PRECISE_ACCURACY_METERS = 500.0;
    /** Maximum accuracy accepted when only approximate/coarse location is granted. */
    public static final double MAX_COARSE_ACCURACY_METERS = 5_000.0;

    public enum FixStatus {
        VALID,
        INVALID_COORDINATES,
        MISSING_TIMESTAMP,
        STALE,
        FUTURE,
        LOW_ACCURACY
    }

    public enum RowState {
        LOCATION_NEEDED,
        LOCATION_OFF,
        SHOW_MY_AREA,
        LOCATING,
        LOCATED_PRECISE,
        LOCATED_APPROXIMATE,
        UNAVAILABLE
    }

    public static final class FixValidation {
        public final boolean accepted;
        public final FixStatus status;

        private FixValidation(boolean accepted, FixStatus status) {
            this.accepted = accepted;
            this.status = status;
        }
    }

    private HomeLocationPolicy() {
    }

    public static boolean isStillFresh(long fixTimestampMillis, long nowMillis) {
        if (fixTimestampMillis <= 0L || nowMillis <= 0L) {
            return false;
        }
        if (fixTimestampMillis > nowMillis + MAX_FUTURE_SKEW_MILLIS) {
            return false;
        }
        return nowMillis - fixTimestampMillis <= MAX_FIX_AGE_MILLIS;
    }

    public static FixValidation validateFix(
            double latitude,
            double longitude,
            double accuracyMeters,
            long timestampMillis,
            long nowMillis,
            boolean coarseOnly) {
        if (!Double.isFinite(latitude)
                || !Double.isFinite(longitude)
                || latitude < -90.0
                || latitude > 90.0
                || longitude < -180.0
                || longitude > 180.0
                || (latitude == 0.0 && longitude == 0.0)) {
            return new FixValidation(false, FixStatus.INVALID_COORDINATES);
        }
        if (timestampMillis <= 0L || nowMillis <= 0L) {
            return new FixValidation(false, FixStatus.MISSING_TIMESTAMP);
        }
        if (timestampMillis > nowMillis + MAX_FUTURE_SKEW_MILLIS) {
            return new FixValidation(false, FixStatus.FUTURE);
        }
        if (nowMillis - timestampMillis > MAX_FIX_AGE_MILLIS) {
            return new FixValidation(false, FixStatus.STALE);
        }
        double maxAccuracy = coarseOnly
                ? MAX_COARSE_ACCURACY_METERS : MAX_PRECISE_ACCURACY_METERS;
        if (!Double.isFinite(accuracyMeters)
                || accuracyMeters <= 0.0
                || accuracyMeters > maxAccuracy) {
            return new FixValidation(false, FixStatus.LOW_ACCURACY);
        }
        return new FixValidation(true, FixStatus.VALID);
    }

    public static RowState resolveRowState(
            boolean hasLocationPermission,
            boolean locationServicesEnabled,
            boolean locating,
            boolean hasFreshFix,
            boolean coarseOnly,
            boolean requestFailed) {
        if (!hasLocationPermission) {
            return RowState.LOCATION_NEEDED;
        }
        if (!locationServicesEnabled) {
            return RowState.LOCATION_OFF;
        }
        if (locating) {
            return RowState.LOCATING;
        }
        if (hasFreshFix) {
            return coarseOnly ? RowState.LOCATED_APPROXIMATE : RowState.LOCATED_PRECISE;
        }
        if (requestFailed) {
            return RowState.UNAVAILABLE;
        }
        return RowState.SHOW_MY_AREA;
    }
}
