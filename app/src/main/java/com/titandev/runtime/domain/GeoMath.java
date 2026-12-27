package com.titandev.runtime.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java geographic math, stop deduplication, and stand-code helpers.
 */
public final class GeoMath {

    public static final double EARTH_RADIUS_METERS = 6_371_000.0;
    public static final double DEFAULT_DEDUP_RADIUS_METERS = 35.0;

    private static final Set<String> STOP_CODE_IGNORED_WORDS = new HashSet<>();

    static {
        STOP_CODE_IGNORED_WORDS.add("BUS");
        STOP_CODE_IGNORED_WORDS.add("STAND");
        STOP_CODE_IGNORED_WORDS.add("STATION");
        STOP_CODE_IGNORED_WORDS.add("DEPOT");
        STOP_CODE_IGNORED_WORDS.add("KSRTC");
        STOP_CODE_IGNORED_WORDS.add("PRIVATE");
        STOP_CODE_IGNORED_WORDS.add("JUNCTION");
        STOP_CODE_IGNORED_WORDS.add("JN");
        STOP_CODE_IGNORED_WORDS.add("STOP");
        STOP_CODE_IGNORED_WORDS.add("MUNICIPAL");
    }

    private GeoMath() {
    }

    /**
     * Haversine great-circle distance in meters.
     */
    public static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double rLat1 = Math.toRadians(lat1);
        double rLat2 = Math.toRadians(lat2);

        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(rLat1) * Math.cos(rLat2)
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
        return EARTH_RADIUS_METERS * c;
    }

    public static double haversineMeters(LatLngPoint a, LatLngPoint b) {
        return haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude);
    }

    /**
     * True when latitude/longitude are finite, in range and not the (0, 0) placeholder used by
     * unresolved stops.
     */
    public static boolean isValidCoordinate(double latitude, double longitude) {
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude)) {
            return false;
        }
        if (latitude < -90.0 || latitude > 90.0 || longitude < -180.0 || longitude > 180.0) {
            return false;
        }
        return Math.abs(latitude) > 1e-9 || Math.abs(longitude) > 1e-9;
    }

    /**
     * Initial great-circle bearing in degrees clockwise from true/map north (0..360), or NaN when
     * either coordinate is invalid.
     */
    public static double initialBearingDegrees(
            double fromLat, double fromLon, double toLat, double toLon) {
        if (!isValidCoordinate(fromLat, fromLon) || !isValidCoordinate(toLat, toLon)) {
            return Double.NaN;
        }
        double rLat1 = Math.toRadians(fromLat);
        double rLat2 = Math.toRadians(toLat);
        double dLon = Math.toRadians(toLon - fromLon);
        double y = Math.sin(dLon) * Math.cos(rLat2);
        double x = Math.cos(rLat1) * Math.sin(rLat2)
                - Math.sin(rLat1) * Math.cos(rLat2) * Math.cos(dLon);
        double theta = Math.toDegrees(Math.atan2(y, x));
        if (!Double.isFinite(theta)) {
            return Double.NaN;
        }
        double normalized = (theta + 360.0) % 360.0;
        if (normalized >= 360.0) {
            normalized = 0.0;
        }
        return normalized;
    }

    /**
     * Result of projecting a point onto a line segment AB.
     */
    public static final class SegmentProjection {
        public final double distanceMeters;
        public final double fractionOnSegment;
        public final LatLngPoint projectedPoint;

        public SegmentProjection(double distanceMeters, double fractionOnSegment, LatLngPoint projectedPoint) {
            this.distanceMeters = distanceMeters;
            this.fractionOnSegment = fractionOnSegment;
            this.projectedPoint = projectedPoint;
        }
    }

    /**
     * Projects point P onto segment AB using equirectangular local approximation (accurate at corridor scale).
     */
    public static SegmentProjection projectPointToSegment(LatLngPoint p, LatLngPoint a, LatLngPoint b) {
        double meanLatRad = Math.toRadians((a.latitude + b.latitude) * 0.5);
        double cosLat = Math.cos(meanLatRad);

        double ax = a.longitude * cosLat;
        double ay = a.latitude;
        double bx = b.longitude * cosLat;
        double by = b.latitude;
        double px = p.longitude * cosLat;
        double py = p.latitude;

        double dx = bx - ax;
        double dy = by - ay;
        double lenSq = dx * dx + dy * dy;

        double t;
        if (lenSq <= 1e-18) {
            t = 0.0;
        } else {
            t = ((px - ax) * dx + (py - ay) * dy) / lenSq;
            t = Math.max(0.0, Math.min(1.0, t));
        }

        double projLat = a.latitude + t * (b.latitude - a.latitude);
        double projLon = a.longitude + t * (b.longitude - a.longitude);
        LatLngPoint projected = new LatLngPoint(projLat, projLon);
        double dist = haversineMeters(p, projected);
        return new SegmentProjection(dist, t, projected);
    }

    /**
     * Lightweight stop candidate for deduplication.
     */
    public interface StopCandidate {
        double getLatitude();
        double getLongitude();
        StopType getStopType();
        String getName();
    }

    /**
     * Deduplicates stops within {@code radiusMeters} (typically 35m), keeping the higher-priority StopType.
     */
    public static <T extends StopCandidate> List<T> deduplicateStops(List<T> candidates, double radiusMeters) {
        if (candidates == null || candidates.isEmpty()) {
            return new ArrayList<>();
        }
        List<T> kept = new ArrayList<>();
        for (T candidate : candidates) {
            int matchIdx = -1;
            for (int i = 0; i < kept.size(); i++) {
                T existing = kept.get(i);
                double d = haversineMeters(
                        candidate.getLatitude(), candidate.getLongitude(),
                        existing.getLatitude(), existing.getLongitude());
                if (d <= radiusMeters) {
                    matchIdx = i;
                    break;
                }
            }
            if (matchIdx == -1) {
                kept.add(candidate);
            } else {
                T existing = kept.get(matchIdx);
                if (priority(candidate.getStopType()) > priority(existing.getStopType())) {
                    kept.set(matchIdx, candidate);
                }
            }
        }
        return kept;
    }

    private static int priority(StopType type) {
        if (type == StopType.STAND) return 3;
        if (type == StopType.MAJOR_HUB) return 2;
        return 1;
    }

    /**
     * Generates an editable 3-4 uppercase-letter stand code for {@link StopType#STAND} or
     * {@link StopType#MAJOR_HUB}. Always returns {@code null} for {@link StopType#PASSING_STOP}.
     */
    public static String suggestStopCode(String stopName, StopType stopType) {
        if (stopType == null || stopType == StopType.PASSING_STOP) {
            return null;
        }
        if (stopName == null || stopName.trim().isEmpty()) {
            return null;
        }
        String[] rawTokens = stopName.toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9\\s]", " ")
                .trim()
                .split("\\s+");

        List<String> meaningful = new ArrayList<>();
        for (String token : rawTokens) {
            if (!token.isEmpty() && !STOP_CODE_IGNORED_WORDS.contains(token)) {
                meaningful.add(token);
            }
        }
        if (meaningful.isEmpty()) {
            for (String token : rawTokens) {
                if (!token.isEmpty()) {
                    meaningful.add(token);
                }
            }
        }
        if (meaningful.isEmpty()) {
            return null;
        }

        if (meaningful.size() >= 3) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(4, meaningful.size()); i++) {
                sb.append(meaningful.get(i).charAt(0));
            }
            return sb.toString();
        }

        String primary = meaningful.get(0);
        if (meaningful.size() == 2) {
            String second = meaningful.get(1);
            String combined = primary.substring(0, Math.min(2, primary.length()))
                    + second.substring(0, Math.min(2, second.length()));
            return combined.length() >= 3 ? combined : (primary + second).substring(0, Math.min(3, (primary + second).length()));
        }

        if (primary.length() <= 4) {
            return primary;
        }
        StringBuilder code = new StringBuilder();
        code.append(primary.charAt(0));
        for (int i = 1; i < primary.length() && code.length() < 4; i++) {
            char c = primary.charAt(i);
            if ("AEIOU".indexOf(c) < 0) {
                code.append(c);
            }
        }
        for (int i = 1; i < primary.length() && code.length() < 3; i++) {
            char c = primary.charAt(i);
            if (code.indexOf(String.valueOf(c)) < 0) {
                code.append(c);
            }
        }
        return code.toString();
    }

    /**
     * Formats compact corridor headers using stand codes when available on STAND/MAJOR_HUB,
     * and full names for PASSING_STOP or when no code is set.
     */
    public static String formatCompactStopLabel(String stopName, String stopCode, StopType stopType) {
        if (stopType != StopType.PASSING_STOP && stopCode != null && !stopCode.trim().isEmpty()) {
            return stopCode.trim();
        }
        return stopName != null ? stopName : "";
    }

    public static String formatCompactCorridorHeader(
            String originName, String originCode, StopType originType,
            String destName, String destCode, StopType destType) {
        String left = formatCompactStopLabel(originName, originCode, originType);
        String right = formatCompactStopLabel(destName, destCode, destType);
        return left + " -> " + right;
    }
}
