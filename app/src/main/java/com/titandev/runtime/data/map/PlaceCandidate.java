package com.titandev.runtime.data.map;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.domain.StopType;

/**
 * Candidate place or bus stand returned by geocoding / place search.
 */
public final class PlaceCandidate {

    @NonNull
    public final String placeId;

    @NonNull
    public final String displayName;

    @NonNull
    public final String shortName;

    public final double latitude;

    public final double longitude;

    @NonNull
    public final StopType stopType;

    @Nullable
    public final String suggestedStopCode;

    public PlaceCandidate(
            @NonNull String placeId,
            @NonNull String displayName,
            @NonNull String shortName,
            double latitude,
            double longitude,
            @NonNull StopType stopType,
            @Nullable String suggestedStopCode) {
        this.placeId = placeId;
        this.displayName = displayName;
        this.shortName = shortName;
        this.latitude = latitude;
        this.longitude = longitude;
        this.stopType = stopType;
        this.suggestedStopCode = (stopType == StopType.PASSING_STOP) ? null : suggestedStopCode;
    }
}
