package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

/**
 * Pure-Java corridor route snapper.
 * Snaps a GPS coordinate to the route polyline and ordered stop sequence (including mid-route boarding).
 */
public final class RouteSnapper {

    public static final double OFF_ROUTE_THRESHOLD_METERS = 120.0;

    /**
     * Lightweight stop node descriptor for route snapping.
     */
    public static final class StopNode {
        public final String stopId;
        public final double latitude;
        public final double longitude;
        public final double distanceFromOriginKm;
        @Nullable
        public final String coordinateStatus;

        public StopNode(String stopId, double latitude, double longitude, double distanceFromOriginKm) {
            this(stopId, latitude, longitude, distanceFromOriginKm, null);
        }

        public StopNode(
                String stopId,
                double latitude,
                double longitude,
                double distanceFromOriginKm,
                @Nullable String coordinateStatus) {
            this.stopId = stopId;
            this.latitude = latitude;
            this.longitude = longitude;
            this.distanceFromOriginKm = distanceFromOriginKm;
            this.coordinateStatus = coordinateStatus;
        }

        @NonNull
        public StopCoordinatePolicy.Quality coordinateQuality() {
            return StopCoordinatePolicy.classify(true, latitude, longitude, coordinateStatus);
        }

        public boolean isGpsMatchTarget() {
            return StopCoordinatePolicy.isGpsMatchTarget(
                    true, latitude, longitude, coordinateStatus);
        }

        /** Effective distance tolerance for this stop; zero means never a match target. */
        public double matchRadiusMeters(double baseRadiusMeters) {
            return StopCoordinatePolicy.matchRadiusMeters(
                    coordinateQuality(), baseRadiusMeters);
        }
    }

    /**
     * Result of snapping a position onto a route.
     */
    public static final class SnapResult {
        public final double progressFraction;
        public final double distanceToNearestStopMeters;
        public final double distanceOffRouteMeters;
        public final int currentSegmentIndex;
        public final int nearestStopIndex;
        public final double distanceAlongRouteKm;
        public final boolean offRoute;

        public SnapResult(
                double progressFraction,
                double distanceToNearestStopMeters,
                double distanceOffRouteMeters,
                int currentSegmentIndex,
                int nearestStopIndex,
                double distanceAlongRouteKm,
                boolean offRoute) {
            this.progressFraction = progressFraction;
            this.distanceToNearestStopMeters = distanceToNearestStopMeters;
            this.distanceOffRouteMeters = distanceOffRouteMeters;
            this.currentSegmentIndex = currentSegmentIndex;
            this.nearestStopIndex = nearestStopIndex;
            this.distanceAlongRouteKm = distanceAlongRouteKm;
            this.offRoute = offRoute;
        }
    }

    private RouteSnapper() {
    }

    /**
     * Snaps {@code (lat, lon)} onto {@code polyline} and {@code stops}.
     * Searches all segments so mid-route boarding is immediately supported.
     */
    public static SnapResult snap(
            double lat,
            double lon,
            List<LatLngPoint> polyline,
            List<StopNode> stops) {
        if (!GeoMath.isValidCoordinate(lat, lon)) {
            return new SnapResult(0.0, 0.0, Double.MAX_VALUE, 0, -1, 0.0, true);
        }
        if (polyline == null || polyline.size() < 2) {
            return snapToStopsOnly(lat, lon, stops);
        }

        LatLngPoint pos = new LatLngPoint(lat, lon);
        int segmentCount = polyline.size() - 1;
        double[] segmentLengths = new double[segmentCount];
        double totalLengthMeters = 0.0;
        for (int i = 0; i < segmentCount; i++) {
            double len = GeoMath.haversineMeters(polyline.get(i), polyline.get(i + 1));
            segmentLengths[i] = len;
            totalLengthMeters += len;
        }

        int bestSegIdx = 0;
        double bestDistMeters = Double.MAX_VALUE;
        double bestT = 0.0;

        for (int i = 0; i < segmentCount; i++) {
            GeoMath.SegmentProjection proj = GeoMath.projectPointToSegment(
                    pos, polyline.get(i), polyline.get(i + 1));
            if (proj.distanceMeters < bestDistMeters) {
                bestDistMeters = proj.distanceMeters;
                bestSegIdx = i;
                bestT = proj.fractionOnSegment;
            }
        }

        double distanceAlongMeters = 0.0;
        for (int i = 0; i < bestSegIdx; i++) {
            distanceAlongMeters += segmentLengths[i];
        }
        distanceAlongMeters += bestT * segmentLengths[bestSegIdx];

        double progress = totalLengthMeters > 0.0
                ? Math.max(0.0, Math.min(1.0, distanceAlongMeters / totalLengthMeters))
                : 0.0;

        int nearestStopIdx = -1;
        double nearestStopDist = Double.MAX_VALUE;
        if (stops != null) {
            for (int i = 0; i < stops.size(); i++) {
                StopNode stop = stops.get(i);
                if (stop == null || !stop.isGpsMatchTarget()) {
                    continue;
                }
                double d = GeoMath.haversineMeters(lat, lon, stop.latitude, stop.longitude);
                if (d < nearestStopDist) {
                    nearestStopDist = d;
                    nearestStopIdx = i;
                }
            }
        }
        if (nearestStopIdx == -1) {
            nearestStopDist = 0.0;
        }

        boolean isOffRoute = bestDistMeters > OFF_ROUTE_THRESHOLD_METERS;
        return new SnapResult(
                progress,
                nearestStopDist,
                bestDistMeters,
                bestSegIdx,
                nearestStopIdx,
                distanceAlongMeters / 1000.0,
                isOffRoute);
    }

    private static SnapResult snapToStopsOnly(double lat, double lon, List<StopNode> stops) {
        if (stops == null || stops.isEmpty()) {
            return new SnapResult(0.0, 0.0, Double.MAX_VALUE, 0, -1, 0.0, true);
        }
        int nearestIdx = -1;
        double nearestDist = Double.MAX_VALUE;
        for (int i = 0; i < stops.size(); i++) {
            StopNode s = stops.get(i);
            if (s == null || !s.isGpsMatchTarget()) {
                continue;
            }
            double d = GeoMath.haversineMeters(lat, lon, s.latitude, s.longitude);
            if (d < nearestDist) {
                nearestDist = d;
                nearestIdx = i;
            }
        }
        if (nearestIdx < 0) {
            return new SnapResult(0.0, 0.0, Double.MAX_VALUE, 0, -1, 0.0, true);
        }
        double progress = stops.size() > 1 ? (double) nearestIdx / (stops.size() - 1) : 0.0;
        double distKm = stops.get(nearestIdx).distanceFromOriginKm;
        return new SnapResult(
                progress,
                nearestDist,
                nearestDist,
                nearestIdx,
                nearestIdx,
                distKm,
                nearestDist > OFF_ROUTE_THRESHOLD_METERS);
    }
}
