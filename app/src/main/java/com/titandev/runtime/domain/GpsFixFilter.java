package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Pure-Java GPS fix validator and noise filter for live tracking.
 *
 * <p>Rejects invalid coordinates, stale/future fixes, missing or poor accuracy,
 * duplicate/out-of-order timestamps, impossible speed spikes and sudden jumps.
 * Detects signal-loss/long update gaps and returns a {@link Status#SIGNAL_GAP}
 * result so callers can re-anchor without integrating timers or distance across
 * the missing interval.</p>
 */
public final class GpsFixFilter {

    public static final long DEFAULT_MAX_FIX_AGE_MILLIS = BoardingVerifier.MAX_FIX_AGE_MILLIS;
    public static final long DEFAULT_GAP_THRESHOLD_MILLIS = 120_000L;
    public static final double DEFAULT_MAX_ACCURACY_METERS = BoardingVerifier.MAX_ACCURACY_METERS;
    public static final double MAX_PLAUSIBLE_SPEED_KMH = 180.0;
    public static final double SPIKE_ACCURACY_FACTOR = 4.0;
    public static final double SPIKE_BASE_METERS = 200.0;
    public static final double SUDDEN_JUMP_MIN_METERS = 800.0;
    /**
     * Long update intervals can cover real travel; allow up to this speed when scaling the
     * sudden-jump distance threshold so plausible movement across a 20-120s gap is not
     * discarded as a jump. Short-interval jumps remain bounded by the minimum threshold.
     */
    public static final double SUDDEN_JUMP_SPEED_MPS = 30.0;

    public enum Status {
        ACCEPTED,
        SIGNAL_GAP,
        INVALID_COORDINATES,
        STALE_OR_FUTURE,
        MISSING_ACCURACY,
        LOW_ACCURACY,
        DUPLICATE_TIMESTAMP,
        OUT_OF_ORDER_TIMESTAMP,
        SPEED_SPIKE,
        SUDDEN_JUMP
    }

    public static final class FilterResult {
        public final boolean accepted;
        public final boolean gapReset;
        @NonNull
        public final Status status;
        public final long deltaMillis;
        public final double derivedSpeedKmh;
        public final double impliedSpeedKmh;
        public final double distanceFromPreviousMeters;

        FilterResult(
                boolean accepted,
                boolean gapReset,
                @NonNull Status status,
                long deltaMillis,
                double derivedSpeedKmh,
                double impliedSpeedKmh,
                double distanceFromPreviousMeters) {
            this.accepted = accepted;
            this.gapReset = gapReset;
            this.status = status;
            this.deltaMillis = deltaMillis;
            this.derivedSpeedKmh = derivedSpeedKmh;
            this.impliedSpeedKmh = impliedSpeedKmh;
            this.distanceFromPreviousMeters = distanceFromPreviousMeters;
        }
    }

    private final long maxFixAgeMillis;
    private final long gapThresholdMillis;
    private final double maxAccuracyMeters;

    private boolean hasPrevious = false;
    private long previousTimestampMillis = 0L;
    private double previousLatitude = 0.0;
    private double previousLongitude = 0.0;

    public GpsFixFilter() {
        this(DEFAULT_MAX_FIX_AGE_MILLIS, DEFAULT_GAP_THRESHOLD_MILLIS,
                DEFAULT_MAX_ACCURACY_METERS);
    }

    public GpsFixFilter(
            long maxFixAgeMillis,
            long gapThresholdMillis,
            double maxAccuracyMeters) {
        this.maxFixAgeMillis = maxFixAgeMillis > 0L
                ? maxFixAgeMillis : DEFAULT_MAX_FIX_AGE_MILLIS;
        this.gapThresholdMillis = gapThresholdMillis > 0L
                ? gapThresholdMillis : DEFAULT_GAP_THRESHOLD_MILLIS;
        this.maxAccuracyMeters = maxAccuracyMeters > 0.0
                ? maxAccuracyMeters : DEFAULT_MAX_ACCURACY_METERS;
    }

    public void reset() {
        hasPrevious = false;
        previousTimestampMillis = 0L;
        previousLatitude = 0.0;
        previousLongitude = 0.0;
    }

    public boolean hasPrevious() {
        return hasPrevious;
    }

    @NonNull
    public FilterResult observe(@Nullable BoardingVerifier.FixSample fix, long nowMillis) {
        if (fix == null
                || Double.isNaN(fix.latitude)
                || Double.isNaN(fix.longitude)
                || fix.latitude < -90.0
                || fix.latitude > 90.0
                || fix.longitude < -180.0
                || fix.longitude > 180.0) {
            return reject(Status.INVALID_COORDINATES);
        }
        if (fix.timestampMillis <= 0L
                || fix.timestampMillis > nowMillis + BoardingVerifier.MAX_FIX_FUTURE_SKEW_MILLIS
                || nowMillis - fix.timestampMillis > maxFixAgeMillis) {
            return reject(Status.STALE_OR_FUTURE);
        }
        if (!fix.hasAccuracy()) {
            return reject(Status.MISSING_ACCURACY);
        }
        if (fix.accuracyMeters <= 0.0 || fix.accuracyMeters > maxAccuracyMeters) {
            return reject(Status.LOW_ACCURACY);
        }
        if (fix.hasSpeed() && fix.speedKmh > MAX_PLAUSIBLE_SPEED_KMH) {
            return reject(Status.SPEED_SPIKE);
        }

        if (!hasPrevious) {
            double speed = sanitizeReportedSpeed(fix, 0.0);
            acceptAnchor(fix);
            return new FilterResult(true, false, Status.ACCEPTED, 0L,
                    speed, 0.0, 0.0);
        }

        if (fix.timestampMillis == previousTimestampMillis) {
            return reject(Status.DUPLICATE_TIMESTAMP);
        }
        if (fix.timestampMillis < previousTimestampMillis) {
            return reject(Status.OUT_OF_ORDER_TIMESTAMP);
        }

        long deltaMillis = fix.timestampMillis - previousTimestampMillis;
        double distance = GeoMath.haversineMeters(
                previousLatitude, previousLongitude, fix.latitude, fix.longitude);

        if (deltaMillis > gapThresholdMillis) {
            double speed = sanitizeReportedSpeed(fix, 0.0);
            acceptAnchor(fix);
            return new FilterResult(true, true, Status.SIGNAL_GAP, deltaMillis,
                    speed, 0.0, distance);
        }

        double dtSeconds = Math.max(0.001, deltaMillis / 1000.0);
        double impliedSpeedKmh = (distance / dtSeconds) * 3.6;
        if (impliedSpeedKmh > MAX_PLAUSIBLE_SPEED_KMH) {
            return new FilterResult(false, false, Status.SPEED_SPIKE, deltaMillis,
                    0.0, impliedSpeedKmh, distance);
        }
        double jumpLimit = Math.max(
                SUDDEN_JUMP_MIN_METERS,
                Math.max(SPIKE_BASE_METERS,
                        fix.accuracyMeters * SPIKE_ACCURACY_FACTOR + 80.0)
                        + dtSeconds * SUDDEN_JUMP_SPEED_MPS);
        if (distance > jumpLimit) {
            return new FilterResult(false, false, Status.SUDDEN_JUMP, deltaMillis,
                    0.0, impliedSpeedKmh, distance);
        }

        double speed = sanitizeReportedSpeed(fix, impliedSpeedKmh);
        acceptAnchor(fix);
        return new FilterResult(true, false, Status.ACCEPTED, deltaMillis,
                speed, impliedSpeedKmh, distance);
    }

    private double sanitizeReportedSpeed(BoardingVerifier.FixSample fix, double fallback) {
        if (fix.hasSpeed() && !Double.isNaN(fix.speedKmh) && fix.speedKmh >= 0.0) {
            return Math.min(fix.speedKmh, MAX_PLAUSIBLE_SPEED_KMH);
        }
        if (Double.isNaN(fallback) || fallback < 0.0) {
            return 0.0;
        }
        return Math.min(fallback, MAX_PLAUSIBLE_SPEED_KMH);
    }

    private void acceptAnchor(BoardingVerifier.FixSample fix) {
        hasPrevious = true;
        previousTimestampMillis = fix.timestampMillis;
        previousLatitude = fix.latitude;
        previousLongitude = fix.longitude;
    }

    private static FilterResult reject(Status status) {
        return new FilterResult(false, false, status, 0L, 0.0, 0.0, 0.0);
    }
}
