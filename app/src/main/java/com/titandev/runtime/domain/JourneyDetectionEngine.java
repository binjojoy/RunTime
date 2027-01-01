package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Pure-Java evaluator for opt-in automatic bus-journey suggestions.
 *
 * <p>The evaluator only sees evidence collected during a detected in-vehicle window. It rejects
 * walking, weak or short movement, routes where the device travelled in the opposite direction,
 * implausibly fast travel (likely an unrelated car) and low-confidence matches. A suggestion is
 * only created when the movement follows a saved route and its expected direction with enough
 * duration and distance evidence.</p>
 */
public final class JourneyDetectionEngine {

    public static final long MIN_DURATION_MILLIS = 3L * 60_000L;
    public static final int MIN_SAMPLES = 4;
    public static final double MIN_ROUTE_PROGRESS_KM = 0.8;
    public static final double MIN_AVG_SPEED_KMH = 8.0;
    public static final double MAX_AVG_SPEED_KMH = 65.0;
    public static final double MAX_SEGMENT_SPEED_KMH = 90.0;
    public static final double HARD_MAX_SEGMENT_SPEED_KMH = 130.0;
    public static final double MAX_ACCURACY_METERS = 100.0;
    public static final double CORRIDOR_TOLERANCE_METERS = 200.0;
    public static final double MIN_ON_ROUTE_FRACTION = 0.70;
    public static final double STOP_MATCH_RADIUS_METERS = 400.0;
    public static final double MIN_DIRECTION_CONSISTENCY = 0.60;
    public static final double MAX_WALKING_FRACTION = 0.40;
    public static final double MIN_CONFIDENCE = 0.65;
    public static final double MOVING_SPEED_THRESHOLD_KMH = 3.0;
    private static final long MAX_SEGMENT_GAP_MILLIS = 300_000L;
    private static final double EPSILON_KM = 0.001;

    private JourneyDetectionEngine() {
    }

    public enum RejectionReason {
        NONE,
        NOT_IN_VEHICLE,
        WALKING_DOMINANT,
        INSUFFICIENT_SAMPLES,
        INSUFFICIENT_DURATION,
        NO_SAVED_ROUTE,
        NO_ROUTE_MATCH,
        OPPOSITE_DIRECTION,
        WEAK_DIRECTION,
        INSUFFICIENT_ROUTE_PROGRESS,
        WEAK_ENDPOINT_MATCH,
        UNRELATED_VEHICLE,
        LOW_CONFIDENCE
    }

    /**
     * One location fix captured during an in-vehicle detection window.
     */
    public static final class Fix {
        public final long timestampMillis;
        public final double latitude;
        public final double longitude;
        public final double accuracyMeters;

        public Fix(long timestampMillis, double latitude, double longitude, double accuracyMeters) {
            this.timestampMillis = timestampMillis;
            this.latitude = latitude;
            this.longitude = longitude;
            this.accuracyMeters = accuracyMeters;
        }
    }

    /**
     * Ordered stop descriptor for a saved route. Unmapped stops never participate in matching.
     */
    public static final class Stop {
        @NonNull
        public final String stopId;
        @NonNull
        public final String stopName;
        @Nullable
        public final String stopCode;
        public final boolean hasCoordinates;
        public final double latitude;
        public final double longitude;
        public final double distanceFromOriginKm;
        @Nullable
        public final String coordinateStatus;

        public Stop(
                @NonNull String stopId,
                @NonNull String stopName,
                @Nullable String stopCode,
                boolean hasCoordinates,
                double latitude,
                double longitude,
                double distanceFromOriginKm) {
            this(stopId, stopName, stopCode, hasCoordinates, latitude, longitude,
                    distanceFromOriginKm, null);
        }

        public Stop(
                @NonNull String stopId,
                @NonNull String stopName,
                @Nullable String stopCode,
                boolean hasCoordinates,
                double latitude,
                double longitude,
                double distanceFromOriginKm,
                @Nullable String coordinateStatus) {
            this.stopId = stopId;
            this.stopName = stopName;
            this.stopCode = stopCode;
            this.hasCoordinates = hasCoordinates;
            this.latitude = latitude;
            this.longitude = longitude;
            this.distanceFromOriginKm = distanceFromOriginKm;
            this.coordinateStatus = coordinateStatus;
        }

        public boolean isGpsMatchTarget() {
            return StopCoordinatePolicy.isGpsMatchTarget(
                    hasCoordinates, latitude, longitude, coordinateStatus);
        }
    }

    /**
     * Saved route candidate with polyline geometry and ordered stops.
     */
    public static final class Route {
        @NonNull
        public final String routeId;
        @NonNull
        public final String routeName;
        @NonNull
        public final List<LatLngPoint> polyline;
        @NonNull
        public final List<Stop> stops;

        public Route(
                @NonNull String routeId,
                @NonNull String routeName,
                @NonNull List<LatLngPoint> polyline,
                @NonNull List<Stop> stops) {
            this.routeId = routeId;
            this.routeName = routeName;
            this.polyline = polyline != null ? polyline : Collections.emptyList();
            this.stops = stops != null ? stops : Collections.emptyList();
        }
    }

    /**
     * Activity and location evidence for one in-vehicle window.
     */
    public static final class Evidence {
        @NonNull
        public final List<Fix> samples;
        public final boolean inVehicleTransitionObserved;
        public final long inVehicleDurationMillis;
        public final long walkingDurationMillis;
        public final boolean stillObserved;

        public Evidence(
                @NonNull List<Fix> samples,
                boolean inVehicleTransitionObserved,
                long inVehicleDurationMillis,
                long walkingDurationMillis,
                boolean stillObserved) {
            this.samples = samples != null ? samples : Collections.emptyList();
            this.inVehicleTransitionObserved = inVehicleTransitionObserved;
            this.inVehicleDurationMillis = inVehicleDurationMillis;
            this.walkingDurationMillis = walkingDurationMillis;
            this.stillObserved = stillObserved;
        }
    }

    /**
     * Verified candidate offered to the user for confirmation.
     */
    public static final class Suggestion {
        @NonNull
        public final String routeId;
        @NonNull
        public final String routeName;
        @NonNull
        public final String originStopId;
        @NonNull
        public final String originStopName;
        @Nullable
        public final String originStopCode;
        @NonNull
        public final String destinationStopId;
        @NonNull
        public final String destinationStopName;
        @Nullable
        public final String destinationStopCode;
        public final long startMillis;
        public final long endMillis;
        public final long movingSec;
        public final double avgSpeedKmh;
        public final double maxSpeedKmh;
        public final double confidence;
        public final double onRouteFraction;
        public final int sampleCount;

        Suggestion(
                @NonNull String routeId,
                @NonNull String routeName,
                @NonNull String originStopId,
                @NonNull String originStopName,
                @Nullable String originStopCode,
                @NonNull String destinationStopId,
                @NonNull String destinationStopName,
                @Nullable String destinationStopCode,
                long startMillis,
                long endMillis,
                long movingSec,
                double avgSpeedKmh,
                double maxSpeedKmh,
                double confidence,
                double onRouteFraction,
                int sampleCount) {
            this.routeId = routeId;
            this.routeName = routeName;
            this.originStopId = originStopId;
            this.originStopName = originStopName;
            this.originStopCode = originStopCode;
            this.destinationStopId = destinationStopId;
            this.destinationStopName = destinationStopName;
            this.destinationStopCode = destinationStopCode;
            this.startMillis = startMillis;
            this.endMillis = endMillis;
            this.movingSec = movingSec;
            this.avgSpeedKmh = avgSpeedKmh;
            this.maxSpeedKmh = maxSpeedKmh;
            this.confidence = confidence;
            this.onRouteFraction = onRouteFraction;
            this.sampleCount = sampleCount;
        }
    }

    public static final class Result {
        public final boolean accepted;
        @NonNull
        public final RejectionReason reason;
        @Nullable
        public final Suggestion suggestion;

        Result(boolean accepted, @NonNull RejectionReason reason, @Nullable Suggestion suggestion) {
            this.accepted = accepted;
            this.reason = reason;
            this.suggestion = suggestion;
        }
    }

    @NonNull
    public static Result detect(@NonNull Evidence evidence, @NonNull List<Route> routes) {
        if (!evidence.inVehicleTransitionObserved) {
            return rejected(RejectionReason.NOT_IN_VEHICLE);
        }
        if (evidence.inVehicleDurationMillis > 0L
                && evidence.walkingDurationMillis > 0L
                && evidence.walkingDurationMillis
                >= Math.round(evidence.inVehicleDurationMillis * MAX_WALKING_FRACTION)) {
            return rejected(RejectionReason.WALKING_DOMINANT);
        }

        List<Fix> validSamples = sanitizeSamples(evidence.samples);
        if (validSamples.size() < MIN_SAMPLES) {
            return rejected(RejectionReason.INSUFFICIENT_SAMPLES);
        }
        long startMillis = validSamples.get(0).timestampMillis;
        long endMillis = validSamples.get(validSamples.size() - 1).timestampMillis;
        long durationMillis = endMillis - startMillis;
        if (durationMillis < MIN_DURATION_MILLIS) {
            return rejected(RejectionReason.INSUFFICIENT_DURATION);
        }
        if (routes == null || routes.isEmpty()) {
            return rejected(RejectionReason.NO_SAVED_ROUTE);
        }

        Suggestion bestAccepted = null;
        Suggestion bestLowConfidence = null;
        RejectionReason fallback = RejectionReason.NO_ROUTE_MATCH;
        int fallbackPriority = -1;

        for (Route route : routes) {
            if (route == null) {
                continue;
            }
            RouteEvaluation evaluation = evaluateRoute(route, validSamples, durationMillis);
            if (evaluation.suggestion != null) {
                if (evaluation.suggestion.confidence >= MIN_CONFIDENCE) {
                    if (bestAccepted == null
                            || evaluation.suggestion.confidence > bestAccepted.confidence) {
                        bestAccepted = evaluation.suggestion;
                    }
                } else if (bestLowConfidence == null
                        || evaluation.suggestion.confidence > bestLowConfidence.confidence) {
                    bestLowConfidence = evaluation.suggestion;
                }
            } else if (evaluation.reason != null) {
                int priority = reasonPriority(evaluation.reason);
                if (priority > fallbackPriority) {
                    fallbackPriority = priority;
                    fallback = evaluation.reason;
                }
            }
        }

        if (bestAccepted != null) {
            return new Result(true, RejectionReason.NONE, bestAccepted);
        }
        if (bestLowConfidence != null) {
            return rejected(RejectionReason.LOW_CONFIDENCE);
        }
        return rejected(fallback);
    }

    private static int reasonPriority(@NonNull RejectionReason reason) {
        switch (reason) {
            case OPPOSITE_DIRECTION:
                return 7;
            case WEAK_DIRECTION:
                return 6;
            case UNRELATED_VEHICLE:
                return 5;
            case INSUFFICIENT_ROUTE_PROGRESS:
                return 4;
            case WEAK_ENDPOINT_MATCH:
                return 3;
            case NO_ROUTE_MATCH:
                return 2;
            default:
                return 1;
        }
    }

    private static Result rejected(@NonNull RejectionReason reason) {
        return new Result(false, reason, null);
    }

    private static final class RouteEvaluation {
        @Nullable
        final Suggestion suggestion;
        @Nullable
        final RejectionReason reason;

        RouteEvaluation(@Nullable Suggestion suggestion, @Nullable RejectionReason reason) {
            this.suggestion = suggestion;
            this.reason = reason;
        }
    }

    private static final class StopMatch {
        @Nullable
        final Stop stop;
        final double distanceMeters;

        StopMatch(@Nullable Stop stop, double distanceMeters) {
            this.stop = stop;
            this.distanceMeters = distanceMeters;
        }
    }

    private static final class SnappedSample {
        final Fix fix;
        final double progressKm;
        final boolean onRoute;

        SnappedSample(Fix fix, double progressKm, boolean onRoute) {
            this.fix = fix;
            this.progressKm = progressKm;
            this.onRoute = onRoute;
        }
    }

    private static RouteEvaluation evaluateRoute(
            @NonNull Route route,
            @NonNull List<Fix> samples,
            long durationMillis) {
        if (route.polyline.size() < 2 || route.stops.size() < 2) {
            return new RouteEvaluation(null, RejectionReason.NO_ROUTE_MATCH);
        }
        List<BoardingVerifier.StopInput> stopInputs = new ArrayList<>(route.stops.size());
        for (Stop stop : route.stops) {
            stopInputs.add(new BoardingVerifier.StopInput(
                    stop.stopId,
                    stop.hasCoordinates,
                    stop.latitude,
                    stop.longitude,
                    stop.distanceFromOriginKm,
                    stop.coordinateStatus));
        }
        BoardingVerifier.RouteGeometry geometry = BoardingVerifier.RouteGeometry.of(
                route.polyline, stopInputs);
        if (geometry.mappedNodes.size() < 2) {
            return new RouteEvaluation(null, RejectionReason.NO_ROUTE_MATCH);
        }

        List<SnappedSample> snapped = new ArrayList<>(samples.size());
        int onRouteCount = 0;
        for (Fix fix : samples) {
            RouteSnapper.SnapResult snap = geometry.snap(fix.latitude, fix.longitude);
            boolean onRoute = snap.distanceOffRouteMeters <= CORRIDOR_TOLERANCE_METERS;
            if (onRoute) {
                onRouteCount++;
            }
            snapped.add(new SnappedSample(fix, snap.distanceAlongRouteKm, onRoute));
        }
        double onRouteFraction = (double) onRouteCount / (double) samples.size();
        if (onRouteCount < MIN_SAMPLES || onRouteFraction < MIN_ON_ROUTE_FRACTION) {
            return new RouteEvaluation(null, RejectionReason.NO_ROUTE_MATCH);
        }

        List<SnappedSample> onRoute = new ArrayList<>(onRouteCount);
        for (SnappedSample sample : snapped) {
            if (sample.onRoute) {
                onRoute.add(sample);
            }
        }
        double startProgress = onRoute.get(0).progressKm;
        double endProgress = onRoute.get(onRoute.size() - 1).progressKm;
        double netProgressKm = endProgress - startProgress;
        if (netProgressKm <= EPSILON_KM) {
            return new RouteEvaluation(null, RejectionReason.OPPOSITE_DIRECTION);
        }
        double forwardKm = 0.0;
        double backwardKm = 0.0;
        for (int i = 1; i < onRoute.size(); i++) {
            double delta = onRoute.get(i).progressKm - onRoute.get(i - 1).progressKm;
            if (delta > 0.0) {
                forwardKm += delta;
            } else {
                backwardKm += -delta;
            }
        }
        double directionConsistency = forwardKm + backwardKm > 0.0
                ? forwardKm / (forwardKm + backwardKm) : 0.0;
        if (netProgressKm < MIN_ROUTE_PROGRESS_KM) {
            return new RouteEvaluation(null, RejectionReason.INSUFFICIENT_ROUTE_PROGRESS);
        }
        if (directionConsistency < MIN_DIRECTION_CONSISTENCY) {
            return new RouteEvaluation(null, RejectionReason.WEAK_DIRECTION);
        }

        Fix firstFix = samples.get(0);
        Fix lastFix = samples.get(samples.size() - 1);
        StopMatch originMatch = nearestStop(route.stops, firstFix.latitude, firstFix.longitude);
        StopMatch destinationMatch = nearestStop(
                route.stops, lastFix.latitude, lastFix.longitude);
        if (originMatch.stop == null || destinationMatch.stop == null
                || originMatch.distanceMeters > STOP_MATCH_RADIUS_METERS
                || destinationMatch.distanceMeters > STOP_MATCH_RADIUS_METERS) {
            return new RouteEvaluation(null, RejectionReason.WEAK_ENDPOINT_MATCH);
        }
        int originIndex = route.stops.indexOf(originMatch.stop);
        int destinationIndex = route.stops.indexOf(destinationMatch.stop);
        if (destinationIndex < originIndex) {
            return new RouteEvaluation(null, RejectionReason.OPPOSITE_DIRECTION);
        }
        if (destinationIndex == originIndex) {
            return new RouteEvaluation(null, RejectionReason.INSUFFICIENT_ROUTE_PROGRESS);
        }

        double durationHours = durationMillis / 3_600_000.0;
        double avgSpeedKmh = durationHours > 0.0 ? netProgressKm / durationHours : 0.0;
        double maxSegmentSpeedKmh = 0.0;
        int highSpeedSegments = 0;
        long movingMillis = 0L;
        for (int i = 1; i < onRoute.size(); i++) {
            SnappedSample prev = onRoute.get(i - 1);
            SnappedSample curr = onRoute.get(i);
            long dtMillis = curr.fix.timestampMillis - prev.fix.timestampMillis;
            if (dtMillis <= 0L || dtMillis > MAX_SEGMENT_GAP_MILLIS) {
                continue;
            }
            double meters = GeoMath.haversineMeters(
                    prev.fix.latitude, prev.fix.longitude,
                    curr.fix.latitude, curr.fix.longitude);
            double speedKmh = (meters / (dtMillis / 1000.0)) * 3.6;
            if (speedKmh > maxSegmentSpeedKmh) {
                maxSegmentSpeedKmh = speedKmh;
            }
            if (speedKmh > MAX_SEGMENT_SPEED_KMH) {
                highSpeedSegments++;
            }
            if (speedKmh >= MOVING_SPEED_THRESHOLD_KMH) {
                movingMillis += dtMillis;
            }
        }

        if (maxSegmentSpeedKmh > HARD_MAX_SEGMENT_SPEED_KMH
                || highSpeedSegments >= 2
                || avgSpeedKmh > MAX_AVG_SPEED_KMH) {
            return new RouteEvaluation(null, RejectionReason.UNRELATED_VEHICLE);
        }
        if (avgSpeedKmh < MIN_AVG_SPEED_KMH || maxSegmentSpeedKmh < 12.0) {
            return new RouteEvaluation(null, RejectionReason.INSUFFICIENT_ROUTE_PROGRESS);
        }

        double originProximity = clamp01(1.0 - originMatch.distanceMeters / STOP_MATCH_RADIUS_METERS);
        double destinationProximity = clamp01(
                1.0 - destinationMatch.distanceMeters / STOP_MATCH_RADIUS_METERS);
        double endpointScore = (originProximity + destinationProximity) * 0.5;
        double durationScore = clamp01(durationMillis / 600_000.0);
        double distanceScore = clamp01(
                (netProgressKm - MIN_ROUTE_PROGRESS_KM) / (3.0 - MIN_ROUTE_PROGRESS_KM));
        double speedScore;
        if (avgSpeedKmh >= 12.0 && avgSpeedKmh <= 50.0) {
            speedScore = 1.0;
        } else if (avgSpeedKmh < 12.0) {
            speedScore = clamp01(
                    (avgSpeedKmh - MIN_AVG_SPEED_KMH) / (12.0 - MIN_AVG_SPEED_KMH));
        } else {
            speedScore = clamp01(
                    (MAX_AVG_SPEED_KMH - avgSpeedKmh) / (MAX_AVG_SPEED_KMH - 50.0));
        }
        double confidence = 0.30 * clamp01(onRouteFraction)
                + 0.20 * clamp01(directionConsistency)
                + 0.20 * endpointScore
                + 0.10 * durationScore
                + 0.10 * distanceScore
                + 0.10 * speedScore;
        confidence = Math.max(0.0, Math.min(1.0, confidence));

        Suggestion suggestion = new Suggestion(
                route.routeId,
                route.routeName,
                originMatch.stop.stopId,
                originMatch.stop.stopName,
                originMatch.stop.stopCode,
                destinationMatch.stop.stopId,
                destinationMatch.stop.stopName,
                destinationMatch.stop.stopCode,
                firstFix.timestampMillis,
                lastFix.timestampMillis,
                movingMillis / 1000L,
                avgSpeedKmh,
                maxSegmentSpeedKmh,
                confidence,
                onRouteFraction,
                samples.size());
        return new RouteEvaluation(suggestion, null);
    }

    @NonNull
    private static List<Fix> sanitizeSamples(@NonNull List<Fix> samples) {
        List<Fix> filtered = new ArrayList<>();
        for (Fix fix : samples) {
            if (fix == null) {
                continue;
            }
            if (fix.timestampMillis <= 0L) {
                continue;
            }
            if (!GeoMath.isValidCoordinate(fix.latitude, fix.longitude)) {
                continue;
            }
            if (Double.isNaN(fix.accuracyMeters)
                    || fix.accuracyMeters <= 0.0
                    || fix.accuracyMeters > MAX_ACCURACY_METERS) {
                continue;
            }
            filtered.add(fix);
        }
        Collections.sort(filtered, Comparator.comparingLong((Fix f) -> f.timestampMillis));
        List<Fix> unique = new ArrayList<>(filtered.size());
        long lastTimestamp = Long.MIN_VALUE;
        for (Fix fix : filtered) {
            if (fix.timestampMillis == lastTimestamp) {
                continue;
            }
            unique.add(fix);
            lastTimestamp = fix.timestampMillis;
        }
        return unique;
    }

    @NonNull
    private static StopMatch nearestStop(
            @NonNull List<Stop> stops, double latitude, double longitude) {
        Stop best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Stop stop : stops) {
            if (stop == null || !stop.isGpsMatchTarget()) {
                continue;
            }
            double distance = GeoMath.haversineMeters(
                    latitude, longitude, stop.latitude, stop.longitude);
            double radius = StopCoordinatePolicy.matchRadiusMeters(
                    StopCoordinatePolicy.classify(
                            stop.hasCoordinates, stop.latitude, stop.longitude,
                            stop.coordinateStatus),
                    STOP_MATCH_RADIUS_METERS);
            if (distance <= radius && distance < bestDistance) {
                bestDistance = distance;
                best = stop;
            }
        }
        return new StopMatch(best, best == null ? Double.MAX_VALUE : bestDistance);
    }

    private static double clamp01(double value) {
        if (Double.isNaN(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }
}
