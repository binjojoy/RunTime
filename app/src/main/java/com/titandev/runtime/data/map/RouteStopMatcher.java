package com.titandev.runtime.data.map;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.domain.GeoMath;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.RouteSnapper;
import com.titandev.runtime.domain.StopCoordinatePolicy;
import com.titandev.runtime.domain.StopType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Matches raw OSM stop candidates against a fetched route geometry.
 *
 * <p>Matching rules:</p>
 * <ul>
 *   <li>same-OSM objects and nearby, same-named platform/stop-position representations
 *       are deduplicated; route progress alone never merges separate stops;</li>
 *   <li>each candidate is projected onto the route polyline; candidates farther than
 *       {@link #MAX_SNAP_DISTANCE_METERS} from the route are rejected;</li>
 *   <li>accepted stops are sorted by route progress (distance along the route from
 *       the origin), not by their order in the Overpass response;</li>
 *   <li>the original OSM coordinates are preserved; no midpoint is substituted.</li>
 * </ul>
 */
public final class RouteStopMatcher {

    /** Maximum distance (meters) a candidate may be from the route geometry. */
    public static final double MAX_SNAP_DISTANCE_METERS = 120.0;
    /** Maximum proximity (meters) for merging same-named stop representations. */
    public static final double DEDUP_RADIUS_METERS = 12.0;
    /** Distance (meters) within which a candidate is considered to be the origin/destination. */
    public static final double ENDPOINT_TOLERANCE_METERS = 150.0;

    private RouteStopMatcher() {
    }

    public static final class MatchResult {
        @NonNull
        public final List<CorridorStop> orderedStops;
        public final int matchedRouteStopCount;
        public final int rejectedOffRouteCount;
        public final int deduplicatedCount;

        private MatchResult(
                @NonNull List<CorridorStop> orderedStops,
                int matchedRouteStopCount,
                int rejectedOffRouteCount,
                int deduplicatedCount) {
            this.orderedStops = orderedStops;
            this.matchedRouteStopCount = matchedRouteStopCount;
            this.rejectedOffRouteCount = rejectedOffRouteCount;
            this.deduplicatedCount = deduplicatedCount;
        }
    }

    private static final class Matched {
        final OverpassStop stop;
        final double distanceAlongKm;
        final double progressFraction;

        Matched(OverpassStop stop, double distanceAlongKm, double progressFraction) {
            this.stop = stop;
            this.distanceAlongKm = distanceAlongKm;
            this.progressFraction = progressFraction;
        }
    }

    /**
     * Builds the ordered stop list for a fetched corridor from the raw OSM candidates.
     *
     * @param origin        selected origin candidate
     * @param destination   selected destination candidate
     * @param polyline      decoded route geometry
     * @param totalDistanceKm route length in km
     * @param totalDurationSec route baseline duration in seconds
     * @param candidates    raw OSM stop candidates (nodes, ways, relation members)
     */
    public static List<CorridorStop> match(
            @NonNull PlaceCandidate origin,
            @NonNull PlaceCandidate destination,
            @NonNull List<LatLngPoint> polyline,
            double totalDistanceKm,
            long totalDurationSec,
            @Nullable List<OverpassStop> candidates) {
        return matchWithStats(origin, destination, polyline, totalDistanceKm,
                totalDurationSec, candidates).orderedStops;
    }

    @NonNull
    public static MatchResult matchWithStats(
            @NonNull PlaceCandidate origin,
            @NonNull PlaceCandidate destination,
            @NonNull List<LatLngPoint> polyline,
            double totalDistanceKm,
            long totalDurationSec,
            @Nullable List<OverpassStop> candidates) {
        int rawCandidateCount = candidates == null ? 0 : candidates.size();
        Map<String, OverpassStop> uniqueByOsmRef = new LinkedHashMap<>();
        if (candidates != null) {
            for (OverpassStop candidate : candidates) {
                uniqueByOsmRef.putIfAbsent(candidate.stopId, candidate);
            }
        }
        List<OverpassStop> uniqueCandidates = new ArrayList<>(uniqueByOsmRef.values());
        int initialDeduplicatedCount = rawCandidateCount - uniqueCandidates.size();

        // Project every candidate onto the route geometry and keep those that lie on it.
        List<Matched> matched = new ArrayList<>();
        int rejectedOffRouteCount = 0;
        for (OverpassStop candidate : uniqueCandidates) {
            if (candidate == null
                    || !GeoMath.isValidCoordinate(
                            candidate.getLatitude(), candidate.getLongitude())) {
                rejectedOffRouteCount++;
                continue;
            }
            RouteSnapper.SnapResult snap = RouteSnapper.snap(
                    candidate.getLatitude(), candidate.getLongitude(), polyline, null);
            if (snap.distanceOffRouteMeters > MAX_SNAP_DISTANCE_METERS) {
                rejectedOffRouteCount++;
                continue;
            }
            matched.add(new Matched(candidate, snap.distanceAlongRouteKm, snap.progressFraction));
        }

        // Sort by route progress, not by Overpass response order.
        matched.sort(Comparator.comparingDouble(a -> a.distanceAlongKm));

        // Merge only co-located representations with the same mapped name. Progress
        // alone is insufficient: distinct stops on opposite sides may share progress.
        List<Matched> unique = new ArrayList<>();
        for (Matched candidate : matched) {
            boolean duplicate = false;
            for (int i = unique.size() - 1; i >= 0; i--) {
                Matched existing = unique.get(i);
                double coordDist = GeoMath.haversineMeters(
                        existing.stop.getLatitude(), existing.stop.getLongitude(),
                        candidate.stop.getLatitude(), candidate.stop.getLongitude());
                if (coordDist > DEDUP_RADIUS_METERS) {
                    continue;
                }
                if (sameNormalizedName(existing.stop.getName(), candidate.stop.getName())) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                unique.add(candidate);
            }
        }

        boolean originCovered = false;
        boolean destCovered = false;
        if (!unique.isEmpty()) {
            Matched first = unique.get(0);
            if (GeoMath.haversineMeters(
                    origin.latitude, origin.longitude,
                    first.stop.getLatitude(), first.stop.getLongitude()) <= ENDPOINT_TOLERANCE_METERS) {
                originCovered = true;
            }
            Matched last = unique.get(unique.size() - 1);
            if (GeoMath.haversineMeters(
                    destination.latitude, destination.longitude,
                    last.stop.getLatitude(), last.stop.getLongitude()) <= ENDPOINT_TOLERANCE_METERS) {
                destCovered = true;
            }
        }

        List<CorridorStop> ordered = new ArrayList<>();
        if (!originCovered) {
            ordered.add(createSyntheticOrigin(origin, ordered.size()));
        }
        for (int i = 0; i < unique.size(); i++) {
            ordered.add(buildMatchedStop(unique.get(i), ordered.size(), totalDistanceKm, totalDurationSec));
        }
        if (!destCovered) {
            ordered.add(createSyntheticDestination(
                    destination, totalDistanceKm, totalDurationSec, ordered.size()));
        }
        return new MatchResult(
                ordered,
                unique.size(),
                rejectedOffRouteCount,
                initialDeduplicatedCount + matched.size() - unique.size());
    }

    private static boolean sameNormalizedName(String first, String second) {
        if (first == null || second == null) {
            return false;
        }
        String normalizedFirst = first.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", "");
        String normalizedSecond = second.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", "");
        return !normalizedFirst.isEmpty() && normalizedFirst.equals(normalizedSecond);
    }

    private static CorridorStop createSyntheticOrigin(PlaceCandidate origin, int sequenceOrder) {
        boolean valid = GeoMath.isValidCoordinate(origin.latitude, origin.longitude);
        return new CorridorStop(
                origin.placeId,
                origin.shortName,
                origin.suggestedStopCode,
                origin.stopType,
                true,
                origin.latitude,
                origin.longitude,
                sequenceOrder,
                0.0,
                0L,
                "OSM",
                valid,
                StopCoordinatePolicy.normalizeStatus(
                        valid, origin.latitude, origin.longitude, "mapped_bus_stop"));
    }

    private static CorridorStop createSyntheticDestination(
            PlaceCandidate destination, double totalDistanceKm, long totalDurationSec, int sequenceOrder) {
        boolean valid = GeoMath.isValidCoordinate(destination.latitude, destination.longitude);
        return new CorridorStop(
                destination.placeId,
                destination.shortName,
                destination.suggestedStopCode,
                destination.stopType,
                true,
                destination.latitude,
                destination.longitude,
                sequenceOrder,
                totalDistanceKm,
                totalDurationSec,
                "OSM",
                valid,
                StopCoordinatePolicy.normalizeStatus(
                        valid, destination.latitude, destination.longitude, "mapped_bus_stop"));
    }

    private static CorridorStop buildMatchedStop(
            Matched matched, int sequenceOrder, double totalDistanceKm, long totalDurationSec) {
        OverpassStop stop = matched.stop;
        long offsetSec = totalDistanceKm > 0
                ? Math.round((matched.distanceAlongKm / totalDistanceKm) * totalDurationSec)
                : Math.round(matched.progressFraction * totalDurationSec);
        boolean isMain = stop.getStopType() != StopType.PASSING_STOP;
        return new CorridorStop(
                stop.stopId,
                stop.getName(),
                GeoMath.suggestStopCode(stop.getName(), stop.getStopType()),
                stop.getStopType(),
                isMain,
                stop.getLatitude(),
                stop.getLongitude(),
                sequenceOrder,
                matched.distanceAlongKm,
                offsetSec,
                stop.source,
                true,
                StopCoordinatePolicy.STATUS_MAPPED_BUS_STOP);
    }
}
