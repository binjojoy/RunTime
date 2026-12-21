package com.titandev.runtime.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

import com.titandev.runtime.domain.StopCodeRules;
import com.titandev.runtime.domain.StopType;

/**
 * Room entity representing a bus stop node.
 * PASSING_STOP nodes must keep stopCode = null.
 */
@Entity(tableName = "stops")
public class StopEntity {

    @PrimaryKey
    @NonNull
    public String stopId;

    @NonNull
    public String stopName;

    @Nullable
    public String stopCode;

    @NonNull
    public StopType stopType;

    public boolean isFareStage;

    public double latitude;

    public double longitude;

    public boolean hasCoordinates;

    @NonNull
    public String coordinateStatus;

    public int defaultDwellSec;

    @Nullable
    public String knownCellIds;

    @NonNull
    public String source;

    @Ignore
    public StopEntity(
            @NonNull String stopId,
            @NonNull String stopName,
            @Nullable String stopCode,
            @NonNull StopType stopType,
            boolean isFareStage,
            double latitude,
            double longitude,
            int defaultDwellSec,
            @Nullable String knownCellIds,
            @NonNull String source) {
        this(
                stopId,
                stopName,
                stopCode,
                stopType,
                isFareStage,
                latitude,
                longitude,
                defaultDwellSec,
                knownCellIds,
                source,
                true,
                "mapped_bus_stop");
    }

    public StopEntity(
            @NonNull String stopId,
            @NonNull String stopName,
            @Nullable String stopCode,
            @NonNull StopType stopType,
            boolean isFareStage,
            double latitude,
            double longitude,
            int defaultDwellSec,
            @Nullable String knownCellIds,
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
        this.defaultDwellSec = defaultDwellSec;
        this.knownCellIds = knownCellIds;
        this.source = source;
    }
}
