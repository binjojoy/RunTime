package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.map.CorridorStop;

import java.util.ArrayList;
import java.util.List;

/**
 * Recalculates ordered stop sequence metadata after add, edit, delete or reorder operations.
 *
 * <p>Mapped stops are projected onto the corridor polyline using {@link RouteSnapper}; the stored
 * coordinate remains the stop's actual coordinate and only progress/distance/baseline values are
 * derived from the projection. Unresolved stops ({@code hasCoordinates == false}) are never snapped,
 * including when their coordinate fields hold {@code 0.0} placeholders; their authored progress and
 * baseline values are preserved (or rescaled from authored progress if geometry exists).</p>
 */
public final class RouteStopOrder {

    private RouteStopOrder() {
    }

    @NonNull
    public static List<CorridorStop> recalculate(
            @NonNull List<CorridorStop> stops,
            @Nullable List<LatLngPoint> polyline,
            double totalDistanceKm,
            long baselineDurationSec) {
        List<CorridorStop> result = new ArrayList<>(stops.size());
        boolean hasGeometry = polyline != null && polyline.size() >= 2;
        for (int index = 0; index < stops.size(); index++) {
            CorridorStop stop = stops.get(index);
            boolean usableCoordinates = stop.hasCoordinates
                    && ManualStopPlacement.isValidCoordinate(stop.latitude, stop.longitude);
            String normalizedCode = StopCodeRules.normalizeCode(stop.stopCode, stop.stopType);
            String coordinateStatus = stop.coordinateStatus;
            if (!usableCoordinates) {
                if (stop.hasCoordinates) {
                    coordinateStatus = "invalid_coordinates";
                } else if (coordinateStatus == null || coordinateStatus.trim().isEmpty()
                        || "mapped_bus_stop".equals(coordinateStatus)) {
                    coordinateStatus = "unresolved";
                }
            } else if (coordinateStatus == null || coordinateStatus.trim().isEmpty()) {
                coordinateStatus = "mapped_bus_stop";
            }

            double distanceKm = Double.isFinite(stop.distanceFromOriginKm)
                    ? Math.max(0.0, stop.distanceFromOriginKm) : 0.0;
            double progressFraction = 0.0;
            long offsetSec = Math.max(0L, stop.mapBaselineOffsetSec);

            if (usableCoordinates && hasGeometry) {
                RouteSnapper.SnapResult snap = RouteSnapper.snap(
                        stop.latitude, stop.longitude, polyline, null);
                distanceKm = Math.max(0.0, snap.distanceAlongRouteKm);
                progressFraction = Math.max(0.0, Math.min(1.0, snap.progressFraction));
                offsetSec = ManualStopPlacement.computeBaselineOffsetSec(
                        distanceKm, progressFraction, totalDistanceKm, baselineDurationSec);
            } else if (usableCoordinates) {
                // Geometry is unavailable: keep the stored coordinate and progress, but recompute
                // the offset from the distance ratio when possible.
                if (Double.isFinite(totalDistanceKm) && totalDistanceKm > 0.0) {
                    offsetSec = ManualStopPlacement.computeBaselineOffsetSec(
                            distanceKm, distanceKm / totalDistanceKm,
                            totalDistanceKm, baselineDurationSec);
                }
            } else {
                // Unresolved stop: never use placeholder coordinates for geospatial math.
                if (Double.isFinite(totalDistanceKm) && totalDistanceKm > 0.0) {
                    offsetSec = ManualStopPlacement.computeBaselineOffsetSec(
                            distanceKm, distanceKm / totalDistanceKm,
                            totalDistanceKm, baselineDurationSec);
                }
            }

            result.add(new CorridorStop(
                    stop.stopId,
                    stop.stopName,
                    normalizedCode,
                    stop.stopType,
                    stop.isFareStage,
                    stop.latitude,
                    stop.longitude,
                    index,
                    distanceKm,
                    offsetSec,
                    stop.source,
                    usableCoordinates,
                    coordinateStatus));
        }
        return result;
    }
}
