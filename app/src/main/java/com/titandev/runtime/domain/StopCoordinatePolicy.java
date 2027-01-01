package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Central coordinate validity and quality policy for route stops.
 *
 * <p>A boolean {@code hasCoordinates} flag alone is not sufficient: a stop may have no
 * coordinates, carry legacy invalid values, or carry a real pin whose quality is only an
 * approximate anchor, a candidate match, a GTFS map anchor, or a pin explicitly flagged as
 * conflicting with the route geometry. Every consumer that projects, distances, matches or
 * detects stops must classify the stop through this policy instead of trusting the boolean.</p>
 *
 * <p>Quality semantics:</p>
 * <ul>
 *   <li>{@link Quality#MAPPED}: mapped bus stop/station, manual placement or adjusted stop,
 *       or a legacy row with valid coordinates and no explicit status. Survey-grade target.</li>
 *   <li>{@link Quality#APPROXIMATE}: {@code approximate_*}, {@code gtfs_map_anchor},
 *       {@code candidate_match}, {@code multiple_platform_candidate} or any unknown non-empty
 *       status. Usable as a route anchor but never treated as survey-grade; GPS matching uses a
 *       widened tolerance and the UI must surface the quality.</li>
 *   <li>{@link Quality#CONFLICT}: {@code route_geometry_conflict}, {@code location_conflict},
 *       {@code manual_confirmation_required}. The pin is retained for display/editing with its
 *       metadata, but it never participates in GPS matching, geofencing or simulated arrival.</li>
 *   <li>{@link Quality#UNRESOLVED}: missing, unresolved or invalid coordinates. Never used in
 *       geospatial math, ordered only, and never a GPS match target.</li>
 * </ul>
 */
public final class StopCoordinatePolicy {

    public enum Quality {
        UNRESOLVED,
        CONFLICT,
        APPROXIMATE,
        MAPPED
    }

    public static final String STATUS_UNRESOLVED = "unresolved";
    public static final String STATUS_INVALID = "invalid_coordinates";
    public static final String STATUS_MAPPED_BUS_STOP = "mapped_bus_stop";
    public static final String STATUS_MAPPED_BUS_STATION = "mapped_bus_station";
    public static final String STATUS_MANUAL_PROJECTED = "manual_place_projected";
    public static final String STATUS_MANUAL_ADJUSTED = "manual_adjusted";
    public static final String STATUS_ROUTE_GEOMETRY_CONFLICT = "route_geometry_conflict";
    public static final String STATUS_LOCATION_CONFLICT = "location_conflict";
    public static final String STATUS_MANUAL_CONFIRMATION_REQUIRED = "manual_confirmation_required";

    /**
     * Widened stop-match tolerance for approximate anchors. Matches the existing route
     * off-route threshold / endpoint tolerance (120–150 m) rather than claiming an approximate
     * pin is accurate to a survey-grade 80 m stop radius.
     */
    public static final double APPROXIMATE_MATCH_TOLERANCE_METERS = 150.0;

    private StopCoordinatePolicy() {
    }

    @NonNull
    public static Quality classify(
            boolean hasCoordinates,
            double latitude,
            double longitude,
            @Nullable String coordinateStatus) {
        if (!hasCoordinates || !GeoMath.isValidCoordinate(latitude, longitude)) {
            return Quality.UNRESOLVED;
        }
        return classifyStatus(coordinateStatus);
    }

    /**
     * Status-only classification for inputs that already carry a boolean mapped/valid flag and
     * no raw coordinates. Unresolved/invalid/conflicting statuses are rejected; mapped and
     * approximate statuses remain usable as non-survey-grade match targets where applicable.
     */
    @NonNull
    public static Quality classifyStatus(@Nullable String coordinateStatus) {
        String status = normalizedToken(coordinateStatus);
        if (STATUS_UNRESOLVED.equals(status) || STATUS_INVALID.equals(status)) {
            return Quality.UNRESOLVED;
        }
        if (isConflictStatus(status)) {
            return Quality.CONFLICT;
        }
        if (STATUS_MAPPED_BUS_STOP.equals(status)
                || STATUS_MAPPED_BUS_STATION.equals(status)
                || STATUS_MANUAL_PROJECTED.equals(status)
                || STATUS_MANUAL_ADJUSTED.equals(status)) {
            return Quality.MAPPED;
        }
        if (status.isEmpty()) {
            return Quality.MAPPED;
        }
        // approximate_*, gtfs_map_anchor, candidate_match, multiple_platform_candidate and any
        // unknown non-empty status are treated conservatively as approximate.
        return Quality.APPROXIMATE;
    }

    public static boolean isMappedStatus(@Nullable String coordinateStatus) {
        return classifyStatus(coordinateStatus) == Quality.MAPPED;
    }

    public static boolean isConflictStatus(@Nullable String coordinateStatus) {
        String status = normalizedToken(coordinateStatus);
        return STATUS_ROUTE_GEOMETRY_CONFLICT.equals(status)
                || STATUS_LOCATION_CONFLICT.equals(status)
                || STATUS_MANUAL_CONFIRMATION_REQUIRED.equals(status);
    }

    public static boolean isUnresolvedStatus(@Nullable String coordinateStatus) {
        String status = normalizedToken(coordinateStatus);
        return STATUS_UNRESOLVED.equals(status) || STATUS_INVALID.equals(status);
    }

    /**
     * Status-only gate used where only a boolean mapped flag and a status string are available.
     * Approximate anchors remain matchable (with widened tolerance); conflict, unresolved and
     * invalid statuses are never match targets.
     */
    public static boolean isQualityMatchable(@Nullable String coordinateStatus) {
        Quality quality = classifyStatus(coordinateStatus);
        return quality == Quality.MAPPED || quality == Quality.APPROXIMATE;
    }

    /** True when a real pin exists (including approximate/conflicting pins flagged by metadata). */
    public static boolean hasPin(
            boolean hasCoordinates,
            double latitude,
            double longitude,
            @Nullable String coordinateStatus) {
        return classify(hasCoordinates, latitude, longitude, coordinateStatus) != Quality.UNRESOLVED;
    }

    /**
     * True when the point can be used as a route geometry/endpoint anchor. Conflicting pins must
     * be confirmed first; unresolved stops have no anchor.
     */
    public static boolean isUsableAnchor(
            boolean hasCoordinates,
            double latitude,
            double longitude,
            @Nullable String coordinateStatus) {
        Quality quality = classify(hasCoordinates, latitude, longitude, coordinateStatus);
        return quality == Quality.MAPPED || quality == Quality.APPROXIMATE;
    }

    /**
     * True when the stop may participate in GPS stop matching, geofencing, boarding/alighting
     * detection or simulated stop arrival. Conflict and unresolved stops never qualify.
     */
    public static boolean isGpsMatchTarget(
            boolean hasCoordinates,
            double latitude,
            double longitude,
            @Nullable String coordinateStatus) {
        return isUsableAnchor(hasCoordinates, latitude, longitude, coordinateStatus);
    }

    /** True only for survey-grade mapped stops, used for truthful UI/reporting distinctions. */
    public static boolean isSurveyGrade(
            boolean hasCoordinates,
            double latitude,
            double longitude,
            @Nullable String coordinateStatus) {
        return classify(hasCoordinates, latitude, longitude, coordinateStatus) == Quality.MAPPED;
    }

    public static boolean isApproximate(
            boolean hasCoordinates,
            double latitude,
            double longitude,
            @Nullable String coordinateStatus) {
        return classify(hasCoordinates, latitude, longitude, coordinateStatus)
                == Quality.APPROXIMATE;
    }

    public static boolean isConflict(
            boolean hasCoordinates,
            double latitude,
            double longitude,
            @Nullable String coordinateStatus) {
        return classify(hasCoordinates, latitude, longitude, coordinateStatus)
                == Quality.CONFLICT;
    }

    /**
     * Effective stop radius for a match target. Mapped stops keep the configured radius;
     * approximate anchors use a widened tolerance so they never silently act as survey-grade.
     * Conflict/unresolved coordinates return {@code 0.0} (never match).
     */
    public static double matchRadiusMeters(@NonNull Quality quality, double baseRadiusMeters) {
        double base = Double.isFinite(baseRadiusMeters) && baseRadiusMeters > 0.0
                ? baseRadiusMeters : 0.0;
        if (quality == Quality.MAPPED) {
            return base;
        }
        if (quality == Quality.APPROXIMATE) {
            return Math.max(base, APPROXIMATE_MATCH_TOLERANCE_METERS);
        }
        return 0.0;
    }

    public static double matchRadiusMeters(
            boolean hasCoordinates,
            double latitude,
            double longitude,
            @Nullable String coordinateStatus,
            double baseRadiusMeters) {
        return matchRadiusMeters(
                classify(hasCoordinates, latitude, longitude, coordinateStatus),
                baseRadiusMeters);
    }

    public static double matchRadiusMeters(@Nullable String coordinateStatus, double baseRadiusMeters) {
        return matchRadiusMeters(classifyStatus(coordinateStatus), baseRadiusMeters);
    }

    /**
     * Normalizes a stored status so a missing pin never persists as a mapped status and a valid
     * legacy row gets an explicit mapped status. Existing approximate/candidate/conflict
     * metadata is preserved unchanged.
     */
    @NonNull
    public static String normalizeStatus(
            boolean hasCoordinates,
            double latitude,
            double longitude,
            @Nullable String coordinateStatus) {
        String status = coordinateStatus == null ? "" : coordinateStatus.trim();
        boolean validPoint = hasCoordinates && GeoMath.isValidCoordinate(latitude, longitude);
        if (!validPoint) {
            if (hasCoordinates) {
                return STATUS_INVALID;
            }
            if (status.isEmpty()
                    || STATUS_MAPPED_BUS_STOP.equals(status)
                    || STATUS_MAPPED_BUS_STATION.equals(status)
                    || STATUS_MANUAL_PROJECTED.equals(status)
                    || STATUS_MANUAL_ADJUSTED.equals(status)) {
                return STATUS_UNRESOLVED;
            }
            return status;
        }
        if (status.isEmpty()) {
            return STATUS_MAPPED_BUS_STOP;
        }
        return status;
    }

    @NonNull
    private static String normalizedToken(@Nullable String coordinateStatus) {
        return coordinateStatus == null
                ? "" : coordinateStatus.trim().toLowerCase(Locale.ROOT);
    }
}
