package com.titandev.runtime.data.map;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.domain.GeoMath;
import com.titandev.runtime.domain.StopType;

/**
 * A bus-stop candidate collected from Overpass (nodes, ways, or relations).
 * <p>
 * The object preserves the original OSM reference ({@code stopId}) and the source
 * that produced the candidate ({@code source}), so duplicate representations of the
 * same physical stop can be merged without losing provenance.
 */
public final class OverpassStop implements GeoMath.StopCandidate {

    @NonNull
    public final String stopId;

    @NonNull
    public final String name;

    @NonNull
    public final double latitude;

    @NonNull
    public final double longitude;

    @NonNull
    public final StopType stopType;

    @NonNull
    public final String source;

    @Nullable
    public final String osmRef;

    public OverpassStop(
            @NonNull String stopId,
            @NonNull String name,
            double latitude,
            double longitude,
            @NonNull StopType stopType,
            @NonNull String source,
            @Nullable String osmRef) {
        this.stopId = stopId;
        this.name = name;
        this.latitude = latitude;
        this.longitude = longitude;
        this.stopType = stopType;
        this.source = source;
        this.osmRef = osmRef;
    }

    @Override
    public double getLatitude() {
        return latitude;
    }

    @Override
    public double getLongitude() {
        return longitude;
    }

    @Override
    public StopType getStopType() {
        return stopType;
    }

    @Override
    public String getName() {
        return name;
    }
}
