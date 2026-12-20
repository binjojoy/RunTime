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
import com.titandev.runtime.domain.PolylineCodec;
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
            if (!hasValidCoordinates(stops.get(0)) || !hasValidCoordinates(stops.get(stops.size() - 1))) {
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
                if (!hasValidCoordinates(stop)) {
                    if (stop != null && !isBlank(stop.name)) {
                        names.add(stop.name);
                    }
                }
            }
            return names;
        }

        private static boolean hasValidCoordinates(@Nullable Stop stop) {
            return stop != null
                    && stop.latitude != null && stop.longitude != null
                    && Double.isFinite(stop.latitude) && Double.isFinite(stop.longitude)
                    && stop.latitude >= -90.0 && stop.latitude <= 90.0
                    && stop.longitude >= -180.0 && stop.longitude <= 180.0;
        }

        @NonNull
        public FetchedCorridor toFetchedCorridor(@Nullable String attribution) {
            if (!isSaveable()) {
                throw new IllegalStateException(
                        "Saved route needs mapped endpoints and valid route geometry.");
            }
            Stop first = stops.get(0);
            Stop last = stops.get(stops.size() - 1);
            StopType firstType = StopType.valueOf(first.stopType);
            StopType lastType = StopType.valueOf(last.stopType);
            PlaceCandidate origin = new PlaceCandidate(
                    first.stopId, first.name, first.name, first.latitude, first.longitude,
                    firstType, null);
            PlaceCandidate destination = new PlaceCandidate(
                    last.stopId, last.name, last.name, last.latitude, last.longitude,
                    lastType, null);

            List<CorridorStop> corridorStops = new ArrayList<>(stops.size());
            for (Stop stop : stops) {
                corridorStops.add(new CorridorStop(
                        stop.stopId,
                        stop.name,
                        null,
                        StopType.valueOf(stop.stopType),
                        stop.isMain,
                        stop.latitude == null ? 0.0 : stop.latitude,
                        stop.longitude == null ? 0.0 : stop.longitude,
                        stop.sequenceOrder,
                        stop.distanceFromOriginKm,
                        stop.mapBaselineOffsetSec,
                        stop.source == null ? "saved route seed" : stop.source,
                        hasValidCoordinates(stop),
                        stop.coordinateStatus == null
                                ? (hasValidCoordinates(stop) ? "mapped_bus_stop" : "unresolved")
                                : stop.coordinateStatus));
            }
            return new FetchedCorridor(
                    origin,
                    destination,
                    routePolylineEncoded,
                    PolylineCodec.decode(routePolylineEncoded),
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
