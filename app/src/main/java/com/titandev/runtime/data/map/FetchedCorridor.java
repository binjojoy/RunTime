package com.titandev.runtime.data.map;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.domain.LatLngPoint;

import java.util.Collections;
import java.util.List;

/**
 * Dynamically fetched corridor route with polyline, distance, car baseline duration, and ordered stops.
 */
public final class FetchedCorridor {

    @NonNull
    public final PlaceCandidate origin;

    @NonNull
    public final PlaceCandidate destination;

    @NonNull
    public final String polylineEncoded;

    @NonNull
    public final List<LatLngPoint> polylinePoints;

    public final double totalDistanceKm;

    /**
     * Raw OSRM route/driving duration in seconds (map baseline input, not an official bus
     * timetable or bus ETA). Bus estimates scale this value by service class and add dwell.
     */
    public final long carBaselineDurationSec;

    @NonNull
    public final List<CorridorStop> orderedStops;

    @NonNull
    public final String attribution;

    @Nullable
    public final String stopEnrichmentWarning;

    public FetchedCorridor(
            @NonNull PlaceCandidate origin,
            @NonNull PlaceCandidate destination,
            @NonNull String polylineEncoded,
            @NonNull List<LatLngPoint> polylinePoints,
            double totalDistanceKm,
            long carBaselineDurationSec,
            @NonNull List<CorridorStop> orderedStops,
            @NonNull String attribution) {
        this(origin, destination, polylineEncoded, polylinePoints, totalDistanceKm,
                carBaselineDurationSec, orderedStops, attribution, null);
    }

    public FetchedCorridor(
            @NonNull PlaceCandidate origin,
            @NonNull PlaceCandidate destination,
            @NonNull String polylineEncoded,
            @NonNull List<LatLngPoint> polylinePoints,
            double totalDistanceKm,
            long carBaselineDurationSec,
            @NonNull List<CorridorStop> orderedStops,
            @NonNull String attribution,
            @Nullable String stopEnrichmentWarning) {
        this.origin = origin;
        this.destination = destination;
        this.polylineEncoded = polylineEncoded;
        this.polylinePoints = Collections.unmodifiableList(polylinePoints);
        this.totalDistanceKm = totalDistanceKm;
        this.carBaselineDurationSec = carBaselineDurationSec;
        this.orderedStops = Collections.unmodifiableList(orderedStops);
        this.attribution = attribution;
        this.stopEnrichmentWarning = stopEnrichmentWarning;
    }

    /**
     * True when the ordered stop list contains at least one intermediate stop
     * between the origin and the destination entries.
     */
    public boolean hasIntermediateStops() {
        return orderedStops.size() > 2;
    }
}
