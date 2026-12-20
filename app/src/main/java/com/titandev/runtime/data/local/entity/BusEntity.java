package com.titandev.runtime.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;

/**
 * Room entity representing a user-saved bus or fleet service.
 * Route associations live in {@link BusRouteEntity}; a bus record is independent of any route
 * and can be linked to multiple routes without duplication.
 */
@Entity(tableName = "buses")
public class BusEntity {

    @PrimaryKey(autoGenerate = true)
    public long busId;

    @NonNull
    public String displayName;

    @Nullable
    public String fleetOrRegNumber;

    @NonNull
    public Operator operator;

    @NonNull
    public ServiceClass serviceClass;

    @Nullable
    public Integer usualDepartureMinuteOfDay;

    @Nullable
    public String notes;

    public BusEntity(
            @NonNull String displayName,
            @Nullable String fleetOrRegNumber,
            @NonNull Operator operator,
            @NonNull ServiceClass serviceClass,
            @Nullable Integer usualDepartureMinuteOfDay,
            @Nullable String notes) {
        this.displayName = displayName;
        this.fleetOrRegNumber = fleetOrRegNumber;
        this.operator = operator;
        this.serviceClass = serviceClass;
        this.usualDepartureMinuteOfDay = usualDepartureMinuteOfDay;
        this.notes = notes;
    }
}
