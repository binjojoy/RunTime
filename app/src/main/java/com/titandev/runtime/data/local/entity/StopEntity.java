package com.titandev.runtime.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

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

    public int defaultDwellSec;

    @Nullable
    public String knownCellIds;

    @NonNull
    public String source;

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
        this.stopId = stopId;
        this.stopName = stopName;
        this.stopCode = (stopType == StopType.PASSING_STOP) ? null : stopCode;
        this.stopType = stopType;
        this.isFareStage = isFareStage;
        this.latitude = latitude;
        this.longitude = longitude;
        this.defaultDwellSec = defaultDwellSec;
        this.knownCellIds = knownCellIds;
        this.source = source;
    }
}
