package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.entity.TripTelemetrySampleEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Builds a speed-across-route profile exclusively from accepted, stored telemetry samples.
 *
 * <p>No interpolation, smoothing, synthetic points or placeholder data are fabricated. Samples
 * are accepted only when they carry a finite timestamp inside the trip's chronological window,
 * strictly increasing timestamps, usable location accuracy ({@code > 0} and at most the same
 * 100 m acceptance limit used by {@link GpsFixFilter}), a plausible finite speed, a finite
 * route progress in {@code [0, 1]} and a finite non-negative distance along the route. Synthetic
 * debug trips are always reported unavailable so mock data never appears as a real speed chart.
 * Fewer than {@link #MIN_VALID_POINTS} accepted samples are reported unavailable.</p>
 */
public final class SpeedProfileBuilder {

    /** Minimum accepted points required to draw a speed profile line. */
    public static final int MIN_VALID_POINTS = 2;

    public static final double MAX_ACCEPTED_ACCURACY_METERS =
            GpsFixFilter.DEFAULT_MAX_ACCURACY_METERS;

    public static final double MAX_PLAUSIBLE_SPEED_KMH =
            GpsFixFilter.MAX_PLAUSIBLE_SPEED_KMH;

    public enum UnavailableReason {
        NONE,
        NO_TRIP,
        SYNTHETIC_DEBUG_DATA,
        TIME_WINDOW_UNAVAILABLE,
        NO_SAMPLES,
        NOT_ENOUGH_VALID_SAMPLES
    }

    public static final class Point {
        public final long timestampMillis;
        public final double speedKmh;
        public final double progressFraction;
        public final double distanceAlongRouteKm;

        @Nullable
        public final String nearestStopId;

        Point(
                long timestampMillis,
                double speedKmh,
                double progressFraction,
                double distanceAlongRouteKm,
                @Nullable String nearestStopId) {
            this.timestampMillis = timestampMillis;
            this.speedKmh = speedKmh;
            this.progressFraction = progressFraction;
            this.distanceAlongRouteKm = distanceAlongRouteKm;
            this.nearestStopId = nearestStopId;
        }
    }

    public static final class Profile {
        @NonNull
        public final List<Point> points;

        @NonNull
        public final UnavailableReason unavailableReason;

        public final int rejectedSampleCount;

        Profile(
                @NonNull List<Point> points,
                @NonNull UnavailableReason unavailableReason,
                int rejectedSampleCount) {
            this.points = Collections.unmodifiableList(points);
            this.unavailableReason = unavailableReason;
            this.rejectedSampleCount = rejectedSampleCount;
        }

        public boolean isAvailable() {
            return unavailableReason == UnavailableReason.NONE
                    && points.size() >= MIN_VALID_POINTS;
        }

        public double maxPointSpeedKmh() {
            double max = 0.0;
            for (Point point : points) {
                if (point.speedKmh > max) {
                    max = point.speedKmh;
                }
            }
            return max;
        }
    }

    private SpeedProfileBuilder() {
    }

    @NonNull
    public static Profile build(
            @Nullable TripEntity trip,
            @Nullable List<TripTelemetrySampleEntity> samples) {
        if (trip == null) {
            return unavailable(UnavailableReason.NO_TRIP, 0);
        }
        if (trip.isSyntheticDebugData) {
            int count = samples != null ? samples.size() : 0;
            return unavailable(UnavailableReason.SYNTHETIC_DEBUG_DATA, count);
        }
        if (samples == null || samples.isEmpty()) {
            return unavailable(UnavailableReason.NO_SAMPLES, 0);
        }
        long startMillis = trip.getDisplayStartMillis();
        long endMillis = trip.getEffectiveEndMillis();
        if (startMillis <= 0L || endMillis <= startMillis) {
            return unavailable(UnavailableReason.TIME_WINDOW_UNAVAILABLE, samples.size());
        }

        List<TripTelemetrySampleEntity> sorted = new ArrayList<>(samples.size());
        for (TripTelemetrySampleEntity sample : samples) {
            if (sample != null) {
                sorted.add(sample);
            }
        }
        Collections.sort(sorted, new Comparator<TripTelemetrySampleEntity>() {
            @Override
            public int compare(TripTelemetrySampleEntity a, TripTelemetrySampleEntity b) {
                return Long.compare(a.timestampMillis, b.timestampMillis);
            }
        });

        List<Point> validPoints = new ArrayList<>();
        int rejected = 0;
        long lastAcceptedTimestamp = Long.MIN_VALUE;
        for (TripTelemetrySampleEntity sample : sorted) {
            if (sample.tripId != trip.tripId
                    || !isAcceptedSample(sample, startMillis, endMillis)
                    || sample.timestampMillis <= lastAcceptedTimestamp) {
                rejected++;
                continue;
            }
            validPoints.add(new Point(
                    sample.timestampMillis,
                    sample.speedKmh,
                    sample.routeProgressFraction,
                    sample.distanceAlongRouteKm,
                    sample.nearestStopId));
            lastAcceptedTimestamp = sample.timestampMillis;
        }

        if (validPoints.size() < MIN_VALID_POINTS) {
            return new Profile(validPoints,
                    UnavailableReason.NOT_ENOUGH_VALID_SAMPLES, rejected);
        }
        return new Profile(validPoints, UnavailableReason.NONE, rejected);
    }

    private static boolean isAcceptedSample(
            @NonNull TripTelemetrySampleEntity sample,
            long tripStartMillis,
            long tripEndMillis) {
        if (sample.timestampMillis <= 0L
                || sample.timestampMillis < tripStartMillis
                || sample.timestampMillis > tripEndMillis) {
            return false;
        }
        if (sample.locationAccuracyMeters == null
                || !Double.isFinite(sample.locationAccuracyMeters)
                || sample.locationAccuracyMeters <= 0.0
                || sample.locationAccuracyMeters > MAX_ACCEPTED_ACCURACY_METERS) {
            return false;
        }
        if (!Double.isFinite(sample.speedKmh)
                || sample.speedKmh < 0.0
                || sample.speedKmh > MAX_PLAUSIBLE_SPEED_KMH) {
            return false;
        }
        if (!Double.isFinite(sample.routeProgressFraction)
                || sample.routeProgressFraction < 0.0
                || sample.routeProgressFraction > 1.0) {
            return false;
        }
        return Double.isFinite(sample.distanceAlongRouteKm)
                && sample.distanceAlongRouteKm >= 0.0;
    }

    @NonNull
    private static Profile unavailable(
            @NonNull UnavailableReason reason,
            int rejectedSampleCount) {
        return new Profile(new ArrayList<Point>(), reason, rejectedSampleCount);
    }
}
