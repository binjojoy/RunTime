package com.titandev.runtime.data.map;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

/**
 * Dynamic map and transit stop provider abstraction.
 * All methods perform blocking network I/O and MUST be called from a background thread.
 */
public interface MapProvider {

    /**
     * Searches for places/stands matching {@code query}.
     * <p>
     * <strong>IMPORTANT:</strong> Call ONLY on explicit user submit (e.g., search button or IME action).
     * NEVER wire this method to keystroke/autocomplete TextWatcher listeners on public Nominatim.
     */
    @NonNull
    MapResult<List<PlaceCandidate>> searchPlaces(
            @NonNull String query,
            @Nullable Double biasLat,
            @Nullable Double biasLon);

    /**
     * Fetches the driving corridor route, polyline, car baseline duration, and snapped stops
     * between {@code origin} and {@code destination}.
     */
    @NonNull
    MapResult<FetchedCorridor> fetchCorridorRoute(
            @NonNull PlaceCandidate origin,
            @NonNull PlaceCandidate destination);

    /**
     * Reverse geocodes coordinates into a nearest stand or place candidate.
     */
    @NonNull
    MapResult<PlaceCandidate> reverseGeocodeStand(double lat, double lon);

    /**
     * Fetches nearby bus stops within {@code radiusMeters} around {@code (lat, lon)}.
     */
    @NonNull
    MapResult<List<CorridorStop>> fetchNearbyStops(double lat, double lon, int radiusMeters);
}
