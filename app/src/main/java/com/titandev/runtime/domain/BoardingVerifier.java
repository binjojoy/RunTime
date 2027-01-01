package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java evidence checks for live-tracking start, mid-route boarding and sustained departure.
 *
 * <p>Rules:</p>
 * <ul>
 *   <li>Only fresh fixes with usable accuracy can change tracking state or progress.</li>
 *   <li>Only stops whose coordinates are valid AND whose quality is a GPS match target
 *       (mapped or approximate; never unresolved or conflicting) participate in coordinate
 *       matching; unmapped stops stay in the ordered sequence with their original indices.</li>
 *   <li>Departure requires sustained forward movement (speed, displacement, along-route progress
 *       and direction consistency over a configurable minimum duration). Walking around a stop
 *       never satisfies the evidence window.</li>
 * </ul>
 */
public final class BoardingVerifier {

    public static final long MAX_FIX_AGE_MILLIS = 60_000L;
    public static final long MAX_FIX_FUTURE_SKEW_MILLIS = 5_000L;
    public static final double MAX_ACCURACY_METERS = 100.0;

    public static final double DEFAULT_MIN_DEPARTURE_SPEED_KMH = 8.0;
    public static final double DEFAULT_MIN_DEPARTURE_DISPLACEMENT_METERS = 50.0;
    public static final double DEFAULT_MIN_DEPARTURE_PROGRESS_METERS = 60.0;
    public static final long DEFAULT_SUSTAINED_DEPARTURE_SEC = 20L;
    public static final double DIRECTION_TOLERANCE_DEGREES = 65.0;

    private static final double MIN_STEP_BEARING_DISTANCE_METERS = 4.0;
    private static final double PROGRESS_EPSILON_METERS = 0.5;

    private BoardingVerifier() {
    }

    public enum FixQuality {
        OK,
        INVALID_COORDINATES,
        STALE_OR_FUTURE,
        MISSING_ACCURACY,
        LOW_ACCURACY
    }

    public enum VerificationOutcome {
        INVALID_FIX,
        AT_ORIGIN,
        AT_INTERMEDIATE_STOP,
        ELSEWHERE_ALONG_ROUTE,
        OFF_ROUTE,
        OPPOSITE_DIRECTION
    }

    /**
     * Immutable location sample used by the pure-Java verification logic.
     * Missing accuracy/speed/bearing are represented by {@link Double#NaN}.
     */
    public static final class FixSample {
        public final long timestampMillis;
        public final double latitude;
        public final double longitude;
        public final double accuracyMeters;
        public final double speedKmh;
        public final double bearingDegrees;

        public FixSample(
                long timestampMillis,
                double latitude,
                double longitude,
                double accuracyMeters,
                double speedKmh,
                double bearingDegrees) {
            this.timestampMillis = timestampMillis;
            this.latitude = latitude;
            this.longitude = longitude;
            this.accuracyMeters = accuracyMeters;
            this.speedKmh = speedKmh;
            this.bearingDegrees = bearingDegrees;
        }

        public boolean hasAccuracy() {
            return !Double.isNaN(accuracyMeters);
        }

        public boolean hasSpeed() {
            return !Double.isNaN(speedKmh);
        }

        public boolean hasBearing() {
            return !Double.isNaN(bearingDegrees);
        }
    }

    /**
     * Ordered stop descriptor preserving whether the stop has real coordinates.
     */
    public static final class StopInput {
        @NonNull
        public final String stopId;
        public final boolean hasCoordinates;
        public final double latitude;
        public final double longitude;
        public final double distanceFromOriginKm;
        @Nullable
        public final String coordinateStatus;

        public StopInput(
                @NonNull String stopId,
                boolean hasCoordinates,
                double latitude,
                double longitude,
                double distanceFromOriginKm) {
            this(stopId, hasCoordinates, latitude, longitude, distanceFromOriginKm, null);
        }

        public StopInput(
                @NonNull String stopId,
                boolean hasCoordinates,
                double latitude,
                double longitude,
                double distanceFromOriginKm,
                @Nullable String coordinateStatus) {
            this.stopId = stopId;
            this.hasCoordinates = hasCoordinates;
            this.latitude = latitude;
            this.longitude = longitude;
            this.distanceFromOriginKm = distanceFromOriginKm;
            this.coordinateStatus = coordinateStatus;
        }

        @NonNull
        public StopCoordinatePolicy.Quality coordinateQuality() {
            return StopCoordinatePolicy.classify(
                    hasCoordinates, latitude, longitude, coordinateStatus);
        }

        public boolean isGpsMatchTarget() {
            return StopCoordinatePolicy.isGpsMatchTarget(
                    hasCoordinates, latitude, longitude, coordinateStatus);
        }
    }

    /**
     * Route geometry plus mapped-only stop nodes used for snapping and classification.
     */
    public static final class RouteGeometry {
        @NonNull
        public final List<LatLngPoint> polyline;
        @NonNull
        public final List<StopInput> stops;
        @NonNull
        public final List<RouteSnapper.StopNode> mappedNodes;
        @NonNull
        public final List<Integer> mappedRouteIndices;

        private RouteGeometry(
                @NonNull List<LatLngPoint> polyline,
                @NonNull List<StopInput> stops,
                @NonNull List<RouteSnapper.StopNode> mappedNodes,
                @NonNull List<Integer> mappedRouteIndices) {
            this.polyline = polyline;
            this.stops = stops;
            this.mappedNodes = mappedNodes;
            this.mappedRouteIndices = mappedRouteIndices;
        }

        @NonNull
        public static RouteGeometry of(
                @Nullable List<LatLngPoint> polyline,
                @Nullable List<StopInput> stops) {
            List<LatLngPoint> safePolyline = polyline != null
                    ? new ArrayList<>(polyline) : Collections.emptyList();
            List<StopInput> safeStops = stops != null
                    ? new ArrayList<>(stops) : Collections.emptyList();
            List<RouteSnapper.StopNode> nodes = new ArrayList<>();
            List<Integer> indices = new ArrayList<>();
            for (int i = 0; i < safeStops.size(); i++) {
                StopInput stop = safeStops.get(i);
                if (stop == null || !stop.isGpsMatchTarget()) {
                    continue;
                }
                nodes.add(new RouteSnapper.StopNode(
                        stop.stopId,
                        stop.latitude,
                        stop.longitude,
                        stop.distanceFromOriginKm,
                        stop.coordinateStatus));
                indices.add(i);
            }
            return new RouteGeometry(
                    Collections.unmodifiableList(safePolyline),
                    Collections.unmodifiableList(safeStops),
                    Collections.unmodifiableList(nodes),
                    Collections.unmodifiableList(indices));
        }

        @NonNull
        public RouteSnapper.SnapResult snap(double latitude, double longitude) {
            if (mappedNodes.isEmpty()) {
                return new RouteSnapper.SnapResult(
                        0.0, 0.0, Double.MAX_VALUE, 0, -1, 0.0, true);
            }
            return RouteSnapper.snap(latitude, longitude, polyline, mappedNodes);
        }

        @Nullable
        public Integer routeIndexForNearest(int nearestMappedIndex) {
            if (nearestMappedIndex < 0 || nearestMappedIndex >= mappedRouteIndices.size()) {
                return null;
            }
            return mappedRouteIndices.get(nearestMappedIndex);
        }

        public int stopCount() {
            return stops.size();
        }

        /**
         * Forward route tangent bearing in degrees at the snapped segment, or {@code NaN}
         * when no usable geometry exists.
         */
        public double tangentBearingDegrees(int segmentIndex) {
            if (polyline.size() >= 2) {
                int safeIndex = Math.max(0, Math.min(polyline.size() - 2, segmentIndex));
                LatLngPoint a = polyline.get(safeIndex);
                LatLngPoint b = polyline.get(safeIndex + 1);
                return bearingDegrees(a.latitude, a.longitude, b.latitude, b.longitude);
            }
            if (mappedNodes.size() >= 2) {
                int safeIndex = Math.max(0, Math.min(mappedNodes.size() - 2, segmentIndex));
                RouteSnapper.StopNode a = mappedNodes.get(safeIndex);
                RouteSnapper.StopNode b = mappedNodes.get(safeIndex + 1);
                return bearingDegrees(a.latitude, a.longitude, b.latitude, b.longitude);
            }
            return Double.NaN;
        }
    }

    /**
     * Result of classifying an initial fresh fix against the selected route.
     */
    public static final class VerificationResult {
        @NonNull
        public final VerificationOutcome outcome;
        @NonNull
        public final FixQuality fixQuality;
        @Nullable
        public final RouteSnapper.SnapResult snap;
        public final int matchedStopIndex;

        public VerificationResult(
                @NonNull VerificationOutcome outcome,
                @NonNull FixQuality fixQuality,
                @Nullable RouteSnapper.SnapResult snap,
                int matchedStopIndex) {
            this.outcome = outcome;
            this.fixQuality = fixQuality;
            this.snap = snap;
            this.matchedStopIndex = matchedStopIndex;
        }

        public boolean isValidBoardingLocation() {
            return outcome == VerificationOutcome.AT_ORIGIN
                    || outcome == VerificationOutcome.AT_INTERMEDIATE_STOP;
        }
    }

    @NonNull
    public static FixQuality checkFreshnessAndAccuracy(@Nullable FixSample fix, long nowMillis) {
        if (fix == null || !GeoMath.isValidCoordinate(fix.latitude, fix.longitude)) {
            return FixQuality.INVALID_COORDINATES;
        }
        if (fix.timestampMillis <= 0L
                || fix.timestampMillis > nowMillis + MAX_FIX_FUTURE_SKEW_MILLIS
                || nowMillis - fix.timestampMillis > MAX_FIX_AGE_MILLIS) {
            return FixQuality.STALE_OR_FUTURE;
        }
        if (!fix.hasAccuracy() || Double.isNaN(fix.accuracyMeters)) {
            return FixQuality.MISSING_ACCURACY;
        }
        if (fix.accuracyMeters <= 0.0 || fix.accuracyMeters > MAX_ACCURACY_METERS) {
            return FixQuality.LOW_ACCURACY;
        }
        return FixQuality.OK;
    }

    @NonNull
    public static VerificationResult verifyInitialFix(
            @NonNull FixSample fix,
            long nowMillis,
            @NonNull RouteGeometry geometry,
            double stopRadiusMeters) {
        FixQuality quality = checkFreshnessAndAccuracy(fix, nowMillis);
        if (quality != FixQuality.OK) {
            return new VerificationResult(
                    VerificationOutcome.INVALID_FIX, quality, null, -1);
        }
        RouteSnapper.SnapResult snap = geometry.snap(fix.latitude, fix.longitude);
        if (geometry.mappedNodes.isEmpty() || snap.offRoute) {
            return new VerificationResult(
                    VerificationOutcome.OFF_ROUTE, quality, snap, -1);
        }
        if (fix.hasSpeed() && !Double.isNaN(fix.speedKmh)
                && fix.speedKmh >= DEFAULT_MIN_DEPARTURE_SPEED_KMH
                && fix.hasBearing() && !Double.isNaN(fix.bearingDegrees)) {
            double tangent = geometry.tangentBearingDegrees(snap.currentSegmentIndex);
            if (!Double.isNaN(tangent)
                    && !isDirectionConsistent(fix.bearingDegrees, tangent)) {
                return new VerificationResult(
                        VerificationOutcome.OPPOSITE_DIRECTION, quality, snap, -1);
            }
        }
        Integer routeIndex = geometry.routeIndexForNearest(snap.nearestStopIndex);
        if (routeIndex == null || routeIndex < 0 || routeIndex >= geometry.stops.size()) {
            return new VerificationResult(
                    VerificationOutcome.ELSEWHERE_ALONG_ROUTE, quality, snap, -1);
        }
        StopInput matchedStop = geometry.stops.get(routeIndex);
        double effectiveRadius = matchedStop == null
                ? 0.0
                : StopCoordinatePolicy.matchRadiusMeters(
                        matchedStop.coordinateQuality(), stopRadiusMeters);
        if (effectiveRadius <= 0.0
                || snap.distanceToNearestStopMeters > effectiveRadius) {
            return new VerificationResult(
                    VerificationOutcome.ELSEWHERE_ALONG_ROUTE, quality, snap, -1);
        }
        int idx = routeIndex;
        if (idx == 0) {
            return new VerificationResult(
                    VerificationOutcome.AT_ORIGIN, quality, snap, idx);
        }
        if (idx > 0 && idx < geometry.stopCount() - 1) {
            return new VerificationResult(
                    VerificationOutcome.AT_INTERMEDIATE_STOP, quality, snap, idx);
        }
        // Destination stops are not valid new boarding locations.
        return new VerificationResult(
                VerificationOutcome.ELSEWHERE_ALONG_ROUTE, quality, snap, -1);
    }

    /**
     * Tracks consecutive fresh fixes while waiting for departure and confirms only sustained,
     * forward, direction-consistent movement. Any non-moving, inaccurate-in-effect, backward or
     * opposite-direction fix resets the evidence window.
     */
    public static final class DepartureEvidence {
        private boolean active = false;
        private long windowStartMillis = 0L;
        private long lastTimestampMillis = 0L;
        private double anchorLatitude = 0.0;
        private double anchorLongitude = 0.0;
        private double lastLatitude = 0.0;
        private double lastLongitude = 0.0;
        private double startProgressMeters = 0.0;
        private double lastProgressMeters = 0.0;

        public void reset() {
            active = false;
            windowStartMillis = 0L;
            lastTimestampMillis = 0L;
            anchorLatitude = 0.0;
            anchorLongitude = 0.0;
            lastLatitude = 0.0;
            lastLongitude = 0.0;
            startProgressMeters = 0.0;
            lastProgressMeters = 0.0;
        }

        public boolean isActive() {
            return active;
        }

        /**
         * Observes one fresh, on-route fix while waiting at origin or an intermediate stop.
         *
         * @return true only once the sustained departure evidence window is satisfied.
         */
        public boolean observe(
                @NonNull FixSample fix,
                @NonNull RouteSnapper.SnapResult snap,
                @NonNull RouteGeometry geometry,
                long minDurationMillis,
                double minSpeedKmh,
                double minDisplacementMeters,
                double minProgressMeters) {
            if (snap.offRoute) {
                reset();
                return false;
            }
            if (!fix.hasSpeed() || Double.isNaN(fix.speedKmh) || fix.speedKmh < minSpeedKmh) {
                reset();
                return false;
            }

            double progressMeters = snap.distanceAlongRouteKm * 1000.0;
            double tangent = geometry.tangentBearingDegrees(snap.currentSegmentIndex);
            if (fix.hasBearing() && !Double.isNaN(tangent)
                    && !isDirectionConsistent(fix.bearingDegrees, tangent)) {
                reset();
                return false;
            }

            if (!active) {
                active = true;
                windowStartMillis = fix.timestampMillis;
                lastTimestampMillis = fix.timestampMillis;
                anchorLatitude = fix.latitude;
                anchorLongitude = fix.longitude;
                lastLatitude = fix.latitude;
                lastLongitude = fix.longitude;
                startProgressMeters = progressMeters;
                lastProgressMeters = progressMeters;
                return false;
            }

            if (fix.timestampMillis <= lastTimestampMillis) {
                reset();
                return false;
            }
            if (progressMeters <= lastProgressMeters + PROGRESS_EPSILON_METERS) {
                reset();
                return false;
            }

            double stepMeters = GeoMath.haversineMeters(
                    lastLatitude, lastLongitude, fix.latitude, fix.longitude);
            if (stepMeters >= MIN_STEP_BEARING_DISTANCE_METERS && !Double.isNaN(tangent)) {
                double stepBearing = bearingDegrees(
                        lastLatitude, lastLongitude, fix.latitude, fix.longitude);
                if (!isDirectionConsistent(stepBearing, tangent)) {
                    reset();
                    return false;
                }
            }

            lastTimestampMillis = fix.timestampMillis;
            lastLatitude = fix.latitude;
            lastLongitude = fix.longitude;
            lastProgressMeters = progressMeters;

            long durationMillis = fix.timestampMillis - windowStartMillis;
            double displacementMeters = GeoMath.haversineMeters(
                    anchorLatitude, anchorLongitude, fix.latitude, fix.longitude);
            double progressDeltaMeters = progressMeters - startProgressMeters;
            return durationMillis >= minDurationMillis
                    && displacementMeters >= minDisplacementMeters
                    && progressDeltaMeters >= minProgressMeters;
        }
    }

    /**
     * Initial bearing from point A to point B in degrees clockwise from true north.
     */
    public static double bearingDegrees(
            double lat1, double lon1, double lat2, double lon2) {
        if (!GeoMath.isValidCoordinate(lat1, lon1)
                || !GeoMath.isValidCoordinate(lat2, lon2)) {
            return Double.NaN;
        }
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double dLambda = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dLambda) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2)
                - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLambda);
        double degrees = Math.toDegrees(Math.atan2(y, x));
        return (degrees + 360.0) % 360.0;
    }

    public static double angularDifferenceDegrees(double a, double b) {
        double diff = Math.abs(a - b) % 360.0;
        return diff > 180.0 ? 360.0 - diff : diff;
    }

    public static boolean isDirectionConsistent(double movementBearingDegrees, double routeTangentDegrees) {
        if (Double.isNaN(movementBearingDegrees) || Double.isNaN(routeTangentDegrees)) {
            return false;
        }
        return angularDifferenceDegrees(movementBearingDegrees, routeTangentDegrees)
                <= DIRECTION_TOLERANCE_DEGREES;
    }
}
