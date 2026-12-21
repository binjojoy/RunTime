package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * Placement math for manual stops.
 *
 * <p>A manual stop must use a real user-selected {@code PlaceCandidate} coordinate. The chosen
 * coordinate is projected onto the corridor polyline only to calculate route progress, cumulative
 * distance and map-baseline offsets; the selected coordinate itself remains the stored location.
 * Candidates farther than {@link #MAX_OFF_ROUTE_METERS} (matching the route matcher and snapper
 * tolerance) from the route geometry are rejected instead of being silently moved onto the route.
 * No midpoint, endpoint-copy, or {@code (0, 0)} fallback is ever produced here.</p>
 */
public final class ManualStopPlacement {

    /** Maximum distance (meters) a manual stop may lie from the route geometry. */
    public static final double MAX_OFF_ROUTE_METERS = RouteSnapper.OFF_ROUTE_THRESHOLD_METERS;

    /** Tolerance (kilometers) when comparing a stop's route progress with its list neighbors. */
    public static final double ORDER_TOLERANCE_KM = 0.05;

    /** Truthful coordinate status for a real place selected by the user and projected onto the route. */
    public static final String COORDINATE_STATUS_MANUAL_PROJECTED = "manual_place_projected";

    public enum Status {
        OK,
        INVALID_COORDINATES,
        NO_ROUTE_GEOMETRY,
        OFF_ROUTE
    }

    public static final class Result {
        @NonNull
        public final Status status;
        /** True when the projection lies outside the previous/next neighbor progress range. */
        public final boolean orderConflict;
        /** Distance (meters) from the selected coordinate to the nearest point on the route polyline. */
        public final double distanceOffRouteMeters;
        public final double progressFraction;
        public final double distanceFromOriginKm;
        public final long mapBaselineOffsetSec;

        private Result(@NonNull Status status,
                       boolean orderConflict,
                       double distanceOffRouteMeters,
                       double progressFraction,
                       double distanceFromOriginKm,
                       long mapBaselineOffsetSec) {
            this.status = status;
            this.orderConflict = orderConflict;
            this.distanceOffRouteMeters = distanceOffRouteMeters;
            this.progressFraction = progressFraction;
            this.distanceFromOriginKm = distanceFromOriginKm;
            this.mapBaselineOffsetSec = mapBaselineOffsetSec;
        }

        public boolean isSuccess() {
            return status == Status.OK;
        }

        private static Result error(@NonNull Status status, double distanceOffRouteMeters) {
            return new Result(status, false, distanceOffRouteMeters, 0.0, 0.0, 0L);
        }
    }

    private ManualStopPlacement() {
    }

    /**
     * Returns true for finite, in-range coordinates that are not the {@code (0, 0)} unresolved
     * placeholder. Note that {@code hasCoordinates} must still be checked separately.
     */
    public static boolean isValidCoordinate(double latitude, double longitude) {
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude)) {
            return false;
        }
        if (latitude < -90.0 || latitude > 90.0 || longitude < -180.0 || longitude > 180.0) {
            return false;
        }
        return !(Math.abs(latitude) < 1e-12 && Math.abs(longitude) < 1e-12);
    }

    /**
     * Evaluates a selected coordinate against the corridor geometry and neighboring stops.
     *
     * @param latitude              selected real latitude
     * @param longitude             selected real longitude
     * @param polyline              decoded route geometry
     * @param totalDistanceKm       route total distance used for baseline offset scaling
     * @param baselineDurationSec   raw car map baseline duration for the route
     * @param previousDistanceKm    optional progress of the stop before the insertion position
     * @param nextDistanceKm        optional progress of the stop after the insertion position
     */
    @NonNull
    public static Result evaluate(
            double latitude,
            double longitude,
            @Nullable List<LatLngPoint> polyline,
            double totalDistanceKm,
            long baselineDurationSec,
            @Nullable Double previousDistanceKm,
            @Nullable Double nextDistanceKm) {
        if (!isValidCoordinate(latitude, longitude)) {
            return Result.error(Status.INVALID_COORDINATES, Double.NaN);
        }
        if (polyline == null || polyline.size() < 2) {
            return Result.error(Status.NO_ROUTE_GEOMETRY, Double.NaN);
        }

        RouteSnapper.SnapResult snap = RouteSnapper.snap(latitude, longitude, polyline, null);
        if (snap.distanceOffRouteMeters > MAX_OFF_ROUTE_METERS) {
            return Result.error(Status.OFF_ROUTE, snap.distanceOffRouteMeters);
        }

        double distanceKm = Math.max(0.0, snap.distanceAlongRouteKm);
        double progress = Math.max(0.0, Math.min(1.0, snap.progressFraction));
        long offsetSec = computeBaselineOffsetSec(
                distanceKm, progress, totalDistanceKm, baselineDurationSec);

        boolean orderConflict = false;
        if (previousDistanceKm != null && Double.isFinite(previousDistanceKm)
                && distanceKm + ORDER_TOLERANCE_KM < previousDistanceKm) {
            orderConflict = true;
        }
        if (nextDistanceKm != null && Double.isFinite(nextDistanceKm)
                && distanceKm > nextDistanceKm + ORDER_TOLERANCE_KM) {
            orderConflict = true;
        }

        return new Result(
                Status.OK,
                orderConflict,
                snap.distanceOffRouteMeters,
                progress,
                distanceKm,
                offsetSec);
    }

    /**
     * Computes the baseline offset using the existing route-stop matcher model: proportional to
     * distance along the route, falling back to progress fraction when route distance is absent.
     */
    public static long computeBaselineOffsetSec(
            double distanceKm,
            double progressFraction,
            double totalDistanceKm,
            long baselineDurationSec) {
        long safeDuration = Math.max(0L, baselineDurationSec);
        double safeDistance = Double.isFinite(distanceKm) ? Math.max(0.0, distanceKm) : 0.0;
        if (Double.isFinite(totalDistanceKm) && totalDistanceKm > 0.0) {
            return Math.max(0L, Math.round((safeDistance / totalDistanceKm) * safeDuration));
        }
        double safeProgress = Double.isFinite(progressFraction)
                ? Math.max(0.0, Math.min(1.0, progressFraction)) : 0.0;
        return Math.max(0L, Math.round(safeProgress * safeDuration));
    }

    @NonNull
    public static String formatSelectedLocation(@NonNull String label, double latitude, double longitude) {
        return String.format(Locale.US, "%s (%.6f, %.6f)", label, latitude, longitude);
    }
}
