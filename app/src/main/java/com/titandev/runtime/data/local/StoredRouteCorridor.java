package com.titandev.runtime.data.local;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.map.CorridorStop;
import com.titandev.runtime.data.map.FetchedCorridor;
import com.titandev.runtime.data.map.PlaceCandidate;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.ManualStopPlacement;
import com.titandev.runtime.domain.PolylineCodec;
import com.titandev.runtime.domain.StopCodeRules;
import com.titandev.runtime.domain.StopType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Rebuilds an editable {@link FetchedCorridor} from a persisted {@link RouteEntity}, its
 * ordered {@code route_stops} rows and the referenced {@code stops} rows.
 *
 * <p>Coordinates that were never resolved stay explicitly unresolved
 * ({@code hasCoordinates=false}) even when legacy rows carry {@code 0.0} placeholders.
 * Route and stop identifiers are preserved so the edit can update the existing route in place
 * without deleting the parent route, trips, buses or stop logs.</p>
 */
public final class StoredRouteCorridor {

    private StoredRouteCorridor() {
    }

    @NonNull
    public static FetchedCorridor build(
            @NonNull RouteEntity route,
            @Nullable List<RouteStopEntity> routeStops,
            @NonNull Map<String, StopEntity> stopsById) {
        if (route.routePolylineEncoded == null || route.routePolylineEncoded.trim().isEmpty()) {
            throw new IllegalStateException("Saved route is missing route geometry.");
        }
        List<LatLngPoint> polyline = PolylineCodec.decode(route.routePolylineEncoded);
        if (polyline.size() < 2) {
            throw new IllegalStateException("Saved route geometry cannot be decoded.");
        }
        if (routeStops == null || routeStops.size() < 2) {
            throw new IllegalStateException("Saved route has fewer than two stops.");
        }

        List<RouteStopEntity> ordered = new ArrayList<>(routeStops);
        ordered.sort(Comparator.comparingInt(item -> item != null ? item.sequenceOrder : Integer.MAX_VALUE));

        List<CorridorStop> corridorStops = new ArrayList<>(ordered.size());
        for (int index = 0; index < ordered.size(); index++) {
            RouteStopEntity routeStop = ordered.get(index);
            if (routeStop == null || routeStop.stopId == null || routeStop.stopId.trim().isEmpty()) {
                throw new IllegalStateException("Saved route contains a missing stop reference.");
            }
            StopEntity stop = stopsById.get(routeStop.stopId);
            if (stop == null) {
                throw new IllegalStateException("Saved stop could not be loaded: " + routeStop.stopId);
            }
            if (stop.stopName == null || stop.stopName.trim().isEmpty()) {
                throw new IllegalStateException("Saved stop is missing its name: " + stop.stopId);
            }
            StopType stopType = stop.stopType != null ? stop.stopType : StopType.PASSING_STOP;
            boolean hasCoordinates = stop.hasCoordinates
                    && ManualStopPlacement.isValidCoordinate(stop.latitude, stop.longitude);
            String coordinateStatus = stop.coordinateStatus;
            if (!hasCoordinates) {
                if (stop.hasCoordinates) {
                    coordinateStatus = "invalid_coordinates";
                } else if (coordinateStatus == null || coordinateStatus.trim().isEmpty()
                        || "mapped_bus_stop".equals(coordinateStatus)) {
                    coordinateStatus = "unresolved";
                }
            } else if (coordinateStatus == null || coordinateStatus.trim().isEmpty()) {
                coordinateStatus = "mapped_bus_stop";
            }
            double distanceKm = Double.isFinite(routeStop.distanceFromOriginKm)
                    ? Math.max(0.0, routeStop.distanceFromOriginKm) : 0.0;
            corridorStops.add(new CorridorStop(
                    stop.stopId,
                    stop.stopName,
                    StopCodeRules.normalizeCode(stop.stopCode, stopType),
                    stopType,
                    stop.isFareStage,
                    stop.latitude,
                    stop.longitude,
                    index,
                    distanceKm,
                    Math.max(0L, routeStop.mapBaselineOffsetSec),
                    stop.source == null || stop.source.trim().isEmpty() ? "local" : stop.source,
                    hasCoordinates,
                    coordinateStatus));
        }

        CorridorStop first = corridorStops.get(0);
        CorridorStop last = corridorStops.get(corridorStops.size() - 1);
        PlaceCandidate origin = new PlaceCandidate(
                first.stopId,
                first.stopName,
                first.stopName,
                first.latitude,
                first.longitude,
                first.stopType,
                first.stopCode);
        PlaceCandidate destination = new PlaceCandidate(
                last.stopId,
                last.stopName,
                last.stopName,
                last.latitude,
                last.longitude,
                last.stopType,
                last.stopCode);

        double totalDistanceKm = Double.isFinite(route.totalDistanceKm)
                ? Math.max(0.0, route.totalDistanceKm) : 0.0;
        String attribution = route.mapProviderSource == null || route.mapProviderSource.trim().isEmpty()
                ? "local" : route.mapProviderSource.trim();

        return new FetchedCorridor(
                origin,
                destination,
                route.routePolylineEncoded,
                polyline,
                totalDistanceKm,
                Math.max(0L, route.mapBaselineDurationSec),
                corridorStops,
                attribution);
    }
}
