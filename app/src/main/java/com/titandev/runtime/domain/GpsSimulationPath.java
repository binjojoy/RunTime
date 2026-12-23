package com.titandev.runtime.domain;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java synthetic GPS path following a decoded saved-route polyline.
 *
 * <p>Used only by the explicitly activated developer GPS simulation. Simulated trips are flagged
 * synthetic and excluded from history, ETA learning and schedule evidence.</p>
 */
public final class GpsSimulationPath {

    public static final class Position {
        public final double latitude;
        public final double longitude;
        public final double bearingDegrees;

        public Position(double latitude, double longitude, double bearingDegrees) {
            this.latitude = latitude;
            this.longitude = longitude;
            this.bearingDegrees = bearingDegrees;
        }
    }

    private final List<LatLngPoint> points;
    private final double[] cumulativeMeters;
    private final double totalLengthMeters;

    public GpsSimulationPath(@NonNull List<LatLngPoint> polyline) {
        List<LatLngPoint> cleaned = new ArrayList<>();
        if (polyline != null) {
            for (LatLngPoint point : polyline) {
                if (point == null || !isValidCoordinate(point.latitude, point.longitude)) {
                    continue;
                }
                if (cleaned.isEmpty()) {
                    cleaned.add(point);
                } else {
                    LatLngPoint last = cleaned.get(cleaned.size() - 1);
                    if (GeoMath.haversineMeters(last, point) > 0.01) {
                        cleaned.add(point);
                    }
                }
            }
        }
        this.points = cleaned;
        this.cumulativeMeters = new double[cleaned.size()];
        double total = 0.0;
        for (int i = 1; i < cleaned.size(); i++) {
            total += GeoMath.haversineMeters(cleaned.get(i - 1), cleaned.get(i));
            cumulativeMeters[i] = total;
        }
        this.totalLengthMeters = total;
    }

    public boolean isValid() {
        return points.size() >= 2 && totalLengthMeters >= 5.0;
    }

    public double getTotalLengthMeters() {
        return totalLengthMeters;
    }

    /**
     * Projects a coordinate onto the cleaned route polyline and returns the distance along the
     * route in metres. Used by the deterministic simulator to place mapped stops without changing
     * the decoded route geometry.
     */
    public double projectAlongRouteMeters(double latitude, double longitude) {
        if (points.isEmpty()) {
            return 0.0;
        }
        if (points.size() == 1 || totalLengthMeters <= 0.0) {
            return 0.0;
        }
        if (!isValidCoordinate(latitude, longitude)) {
            return 0.0;
        }
        LatLngPoint target = new LatLngPoint(latitude, longitude);
        double bestDistance = Double.MAX_VALUE;
        double bestAlong = 0.0;
        for (int i = 0; i < points.size() - 1; i++) {
            GeoMath.SegmentProjection projection =
                    GeoMath.projectPointToSegment(target, points.get(i), points.get(i + 1));
            if (projection.distanceMeters < bestDistance) {
                bestDistance = projection.distanceMeters;
                double segmentLength = cumulativeMeters[i + 1] - cumulativeMeters[i];
                bestAlong = cumulativeMeters[i] + projection.fractionOnSegment * segmentLength;
            }
        }
        return Math.max(0.0, Math.min(totalLengthMeters, bestAlong));
    }

    @NonNull
    public Position positionAt(double distanceMeters) {
        if (points.isEmpty()) {
            return new Position(0.0, 0.0, 0.0);
        }
        if (points.size() == 1 || totalLengthMeters <= 0.0) {
            LatLngPoint only = points.get(0);
            return new Position(only.latitude, only.longitude, 0.0);
        }
        double clamped = Math.max(0.0, Math.min(totalLengthMeters, distanceMeters));
        int segment = 0;
        for (int i = 1; i < points.size(); i++) {
            if (clamped <= cumulativeMeters[i]) {
                segment = i - 1;
                break;
            }
            segment = i - 1;
        }
        if (segment >= points.size() - 1) {
            segment = points.size() - 2;
        }
        LatLngPoint a = points.get(segment);
        LatLngPoint b = points.get(segment + 1);
        double segmentStart = cumulativeMeters[segment];
        double segmentLength = Math.max(1e-6, cumulativeMeters[segment + 1] - segmentStart);
        double fraction = Math.max(0.0, Math.min(1.0, (clamped - segmentStart) / segmentLength));
        double lat = a.latitude + (b.latitude - a.latitude) * fraction;
        double lon = a.longitude + (b.longitude - a.longitude) * fraction;
        return new Position(lat, lon, initialBearingDegrees(a, b));
    }

    public static double initialBearingDegrees(@NonNull LatLngPoint a, @NonNull LatLngPoint b) {
        double lat1 = Math.toRadians(a.latitude);
        double lat2 = Math.toRadians(b.latitude);
        double dLon = Math.toRadians(b.longitude - a.longitude);
        double y = Math.sin(dLon) * Math.cos(lat2);
        double x = Math.cos(lat1) * Math.sin(lat2)
                - Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLon);
        double bearing = Math.toDegrees(Math.atan2(y, x));
        return (bearing + 360.0) % 360.0;
    }

    public static boolean isValidCoordinate(double latitude, double longitude) {
        return Double.isFinite(latitude) && Double.isFinite(longitude)
                && latitude >= -90.0 && latitude <= 90.0
                && longitude >= -180.0 && longitude <= 180.0
                && !(latitude == 0.0 && longitude == 0.0);
    }
}
