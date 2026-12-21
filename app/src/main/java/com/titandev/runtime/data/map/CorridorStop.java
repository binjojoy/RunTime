package com.titandev.runtime.data.map;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.domain.StopCodeRules;
import com.titandev.runtime.domain.StopType;

/**
 * Ordered stop along a fetched corridor route.
 */
public final class CorridorStop {

    @NonNull
    public final String stopId;

    @NonNull
    public final String stopName;

    @Nullable
    public final String stopCode;

    @NonNull
    public final StopType stopType;

    public final boolean isFareStage;

    public final double latitude;

    public final double longitude;

    public final boolean hasCoordinates;

    @NonNull
    public final String coordinateStatus;

    public final int sequenceOrder;

    public final double distanceFromOriginKm;

    public final long mapBaselineOffsetSec;

    @NonNull
    public final String source;

    public CorridorStop(
            @NonNull String stopId,
            @NonNull String stopName,
            @Nullable String stopCode,
            @NonNull StopType stopType,
            boolean isFareStage,
            double latitude,
            double longitude,
            int sequenceOrder,
            double distanceFromOriginKm,
            long mapBaselineOffsetSec,
            @NonNull String source) {
        this(
                stopId,
                stopName,
                stopCode,
                stopType,
                isFareStage,
                latitude,
                longitude,
                sequenceOrder,
                distanceFromOriginKm,
                mapBaselineOffsetSec,
                source,
                true,
                "mapped_bus_stop");
    }

    public CorridorStop(
            @NonNull String stopId,
            @NonNull String stopName,
            @Nullable String stopCode,
            @NonNull StopType stopType,
            boolean isFareStage,
            double latitude,
            double longitude,
            int sequenceOrder,
            double distanceFromOriginKm,
            long mapBaselineOffsetSec,
            @NonNull String source,
            boolean hasCoordinates,
            @NonNull String coordinateStatus) {
        this.stopId = stopId;
        this.stopName = stopName;
        this.stopCode = StopCodeRules.normalizeCode(stopCode, stopType);
        this.stopType = stopType;
        this.isFareStage = isFareStage;
        this.latitude = latitude;
        this.longitude = longitude;
        this.hasCoordinates = hasCoordinates;
        this.coordinateStatus = coordinateStatus;
        this.sequenceOrder = sequenceOrder;
        this.distanceFromOriginKm = distanceFromOriginKm;
        this.mapBaselineOffsetSec = mapBaselineOffsetSec;
        this.source = source;
    }
}
