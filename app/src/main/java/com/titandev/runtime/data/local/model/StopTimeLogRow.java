package com.titandev.runtime.data.local.model;

import androidx.annotation.Nullable;
import androidx.room.Embedded;

import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.domain.StopType;

/**
 * Read model joining a {@link StopTimeLogEntity} with the stop label used on the trip timeline.
 */
public class StopTimeLogRow {

    @Embedded
    public StopTimeLogEntity log;

    @Nullable
    public String stopName;

    @Nullable
    public String stopCode;

    @Nullable
    public StopType stopType;
}
