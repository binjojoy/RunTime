package com.titandev.runtime.data.local.model;

import androidx.annotation.Nullable;
import androidx.room.Embedded;

import com.titandev.runtime.data.local.entity.TripEntity;

/**
 * Read model joining a completed {@link TripEntity} with its corridor, bus, and terminal stop labels.
 * Labels are nullable because a route, bus, or stop may have been removed locally.
 */
public class TripHistoryRow {

    @Embedded
    public TripEntity trip;

    @Nullable
    public String routeName;

    @Nullable
    public String busDisplayName;

    @Nullable
    public String originStopName;

    @Nullable
    public String originStopCode;

    @Nullable
    public String destinationStopName;

    @Nullable
    public String destinationStopCode;

    @Nullable
    public String alightingStopName;

    @Nullable
    public String alightingStopCode;
}
