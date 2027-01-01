package com.titandev.runtime.data.seed;

import android.content.res.AssetManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.titandev.runtime.data.map.CorridorStop;
import com.titandev.runtime.data.map.FetchedCorridor;
import com.titandev.runtime.data.map.PlaceCandidate;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.ManualStopPlacement;
import com.titandev.runtime.domain.PolylineCodec;
import com.titandev.runtime.domain.StopCoordinatePolicy;
import com.titandev.runtime.domain.StopType;

import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class SavedRouteSeed {

    private static final String ASSET_NAME = "saved_routes.json";
    private static final int SUPPORTED_SCHEMA_VERSION = 1;

    private SavedRouteSeed() {
    }

    @NonNull
    public static Document load(@NonNull AssetManager assets) throws IOException {
        try (InputStream input = assets.open(ASSET_NAME)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            return parse(new String(output.toByteArray(), StandardCharsets.UTF_8));
        }
    }

    @NonNull
    public static Document parse(@NonNull String json) {
        final Document document;
        try {
            document = new Gson().fromJson(json, Document.class);
        } catch (JsonParseException exception) {
            throw new IllegalArgumentException("Saved route data is malformed.", exception);
        }
        if (document == null || document.schemaVersion != SUPPORTED_SCHEMA_VERSION
                || document.routes == null || document.routes.isEmpty()) {
            throw new IllegalArgumentException("Saved route data has an unsupported or empty format.");
        }
        Set<String> routeIds = new HashSet<>();
        for (Route route : document.routes) {
            if (route == null || isBlank(route.routeId) || isBlank(route.name)
                    || route.stops == null || route.stops.isEmpty()
                    || !routeIds.add(route.routeId)) {
                throw new IllegalArgumentException("Saved route data contains an invalid route.");
            }
            for (Stop stop : route.stops) {
                if (stop == null || isBlank(stop.name) || isBlank(stop.stopType)
                        || isBlank(stop.resolution)) {
                    throw new IllegalArgumentException(
                            "Saved route data contains an invalid stop in " + route.routeId + ".");
                }
            }
        }
        return document;
    }

    public static final class Document {
        public int schemaVersion;
        @Nullable public String attribution;
        @Nullable public List<Route> routes;
    }

    public static final class Route {
        @Nullable public String routeId;
        @Nullable public String name;
        @Nullable public String busNote;
        @Nullable public String routePolylineEncoded;
        public boolean geometryComplete;
        @Nullable public Double totalDistanceKm;
        @Nullable public Long mapBaselineDurationSec;
        @Nullable public List<Stop> stops;

        public boolean isSaveable() {
            if (!geometryComplete || isBlank(routePolylineEncoded)
                    || totalDistanceKm == null || !Double.isFinite(totalDistanceKm)
                    || totalDistanceKm <= 0.0 || mapBaselineDurationSec == null
                    || mapBaselineDurationSec < 0 || stops == null || stops.size() < 2) {
                return false;
            }
            if (!isEndpointUsable(stops.get(0))
                    || !isEndpointUsable(stops.get(stops.size() - 1))) {
                return false;
            }
            Set<String> stopIds = new HashSet<>();
            for (int index = 0; index < stops.size(); index++) {
                Stop stop = stops.get(index);
                boolean hasCoordinates = hasValidCoordinates(stop);
                if (stop == null
                        || isBlank(stop.stopId) || isBlank(stop.name)
                        || stop.sequenceOrder != index
                        || (stop.latitude == null) != (stop.longitude == null)
                        || stop.distanceFromOriginKm == null
                        || !Double.isFinite(stop.distanceFromOriginKm)
                        || stop.mapBaselineOffsetSec == null
                        || (hasCoordinates && !"resolved".equals(stop.resolution))
                        || (!hasCoordinates && ("resolved".equals(stop.resolution)
                                || index == 0 || index == stops.size() - 1))
                        || !stopIds.add(stop.stopId)) {
                    return false;
                }
                try {
                    StopType.valueOf(stop.stopType);
                } catch (IllegalArgumentException | NullPointerException exception) {
                    return false;
                }
            }
            List<LatLngPoint> points = PolylineCodec.decode(routePolylineEncoded);
            return points.size() >= 2;
        }

        @NonNull
        public List<String> getUnresolvedStopNames() {
            if (stops == null) {
                return Collections.emptyList();
            }
            List<String> names = new ArrayList<>();
            for (Stop stop : stops) {
                if (stop == null || isBlank(stop.name)) {
                    continue;
                }
                boolean valid = hasValidCoordinates(stop);
                double lat = stop.latitude == null ? 0.0 : stop.latitude;
                double lon = stop.longitude == null ? 0.0 : stop.longitude;
                if (!StopCoordinatePolicy.hasPin(
                        valid, lat, lon, effectiveCoordinateStatus(stop))) {
                    names.add(stop.name);
                }
            }
            return names;
        }

        private static boolean hasValidCoordinates(@Nullable Stop stop) {
            return stop != null
                    && stop.latitude != null && stop.longitude != null
                    && ManualStopPlacement.isValidCoordinate(stop.latitude, stop.longitude);
        }

        @Nullable
        private static String effectiveCoordinateStatus(@Nullable Stop stop) {
            if (stop == null) {
                return null;
            }
            if (!isBlank(stop.coordinateStatus)) {
                return stop.coordinateStatus.trim();
            }
            return "resolved".equals(stop.resolution)
                    ? StopCoordinatePolicy.STATUS_MAPPED_BUS_STOP
                    : StopCoordinatePolicy.STATUS_UNRESOLVED;
        }

        private static boolean isEndpointUsable(@Nullable Stop stop) {
            if (!hasValidCoordinates(stop)) {
                return false;
            }
            return StopCoordinatePolicy.isUsableAnchor(
                    true, stop.latitude, stop.longitude, effectiveCoordinateStatus(stop))
                    && !StopCoordinatePolicy.isConflictStatus(
                            effectiveCoordinateStatus(stop));
        }

        @NonNull
        public FetchedCorridor toFetchedCorridor(@Nullable String attribution) {
            if (!isSaveable()) {
                throw new IllegalStateException(
                        "Saved route needs mapped endpoints and valid route geometry.");
            }
            return buildCorridor(attribution);
        }

        /**
         * Builds a corridor for the saved-route edit workflow. Geometry must be valid, but
         * endpoints or intermediate stops may still be unresolved so the developer can assign
         * a real location while editing. Unresolved stops keep {@code hasCoordinates=false}
         * and {@code 0.0} placeholder coordinates; placeholders are never treated as mapped.
         */
        @NonNull
        public FetchedCorridor toEditableCorridor(@Nullable String attribution) {
            if (stops == null || stops.size() < 2) {
                throw new IllegalStateException("Saved route is missing ordered stops.");
            }
            if (!geometryComplete || isBlank(routePolylineEncoded)
                    || totalDistanceKm == null || !Double.isFinite(totalDistanceKm)
                    || totalDistanceKm <= 0.0 || mapBaselineDurationSec == null
                    || mapBaselineDurationSec < 0) {
                throw new IllegalStateException("Saved route is missing valid geometry.");
            }
            Set<String> stopIds = new HashSet<>();
            for (int index = 0; index < stops.size(); index++) {
                Stop stop = stops.get(index);
                if (stop == null || isBlank(stop.stopId) || isBlank(stop.name)
                        || stop.sequenceOrder != index || !stopIds.add(stop.stopId)
                        || stop.distanceFromOriginKm == null
                        || !Double.isFinite(stop.distanceFromOriginKm)
                        || stop.mapBaselineOffsetSec == null
                        || (stop.latitude == null) != (stop.longitude == null)
                        || (stop.latitude != null && !hasValidCoordinates(stop))) {
                    throw new IllegalStateException(
                            "Saved route contains an invalid stop at position " + index + ".");
                }
                try {
                    StopType.valueOf(stop.stopType);
                } catch (IllegalArgumentException | NullPointerException exception) {
                    throw new IllegalStateException(
                            "Saved route contains an invalid stop type at position " + index + ".");
                }
            }
            return buildCorridor(attribution);
        }

        @NonNull
        private FetchedCorridor buildCorridor(@Nullable String attribution) {
            List<LatLngPoint> points = PolylineCodec.decode(routePolylineEncoded);
            if (points.size() < 2) {
                throw new IllegalStateException("Saved route geometry is invalid.");
            }
            Stop first = stops.get(0);
            Stop last = stops.get(stops.size() - 1);
            StopType firstType = StopType.valueOf(first.stopType);
            StopType lastType = StopType.valueOf(last.stopType);
            PlaceCandidate origin = new PlaceCandidate(
                    first.stopId,
                    first.name,
                    first.name,
                    first.latitude == null ? 0.0 : first.latitude,
                    first.longitude == null ? 0.0 : first.longitude,
                    firstType,
                    null);
            PlaceCandidate destination = new PlaceCandidate(
                    last.stopId,
                    last.name,
                    last.name,
                    last.latitude == null ? 0.0 : last.latitude,
                    last.longitude == null ? 0.0 : last.longitude,
                    lastType,
                    null);

            List<CorridorStop> corridorStops = new ArrayList<>(stops.size());
            for (Stop stop : stops) {
                boolean valid = hasValidCoordinates(stop);
                double latitude = stop.latitude == null ? 0.0 : stop.latitude;
                double longitude = stop.longitude == null ? 0.0 : stop.longitude;
                String effectiveStatus = effectiveCoordinateStatus(stop);
                String status = StopCoordinatePolicy.normalizeStatus(
                        valid, latitude, longitude, effectiveStatus);
                boolean hasCoordinates = StopCoordinatePolicy.hasPin(
                        valid, latitude, longitude, effectiveStatus);
                corridorStops.add(new CorridorStop(
                        stop.stopId,
                        stop.name,
                        null,
                        StopType.valueOf(stop.stopType),
                        stop.isMain,
                        latitude,
                        longitude,
                        stop.sequenceOrder,
                        stop.distanceFromOriginKm,
                        stop.mapBaselineOffsetSec,
                        stop.source == null ? "saved route seed" : stop.source,
                        hasCoordinates,
                        status));
            }
            return new FetchedCorridor(
                    origin,
                    destination,
                    routePolylineEncoded,
                    points,
                    totalDistanceKm,
                    mapBaselineDurationSec,
                    corridorStops,
                    isBlank(attribution) ? "© OpenStreetMap contributors" : attribution);
        }
    }

    public static final class Stop {
        @Nullable public String stopId;
        @Nullable public String name;
        @Nullable public Double latitude;
        @Nullable public Double longitude;
        public boolean isMain;
        @Nullable public String stopType;
        @Nullable public String source;
        @Nullable public String resolution;
        @Nullable public String coordinateStatus;
        @Nullable public String coordinateNotes;
        @Nullable public String coordinateAlternatives;
        @Nullable public Double distanceFromOriginKm;
        @Nullable public Long mapBaselineOffsetSec;
        public int sequenceOrder;
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.trim().isEmpty();
    }
}
