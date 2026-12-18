package com.titandev.runtime.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;

/**
 * Room entity representing a user-saved bus or fleet service.
 */
@Entity(
        tableName = "buses",
        foreignKeys = {
                @ForeignKey(
                        entity = RouteEntity.class,
                        parentColumns = "routeId",
                        childColumns = "primaryRouteId",
                        onDelete = ForeignKey.SET_NULL)
        },
        indices = {
                @Index("primaryRouteId")
        }
)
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
    public String primaryRouteId;

    @Nullable
    public Integer usualDepartureMinuteOfDay;

    @Nullable
    public String notes;

    public BusEntity(
            @NonNull String displayName,
            @Nullable String fleetOrRegNumber,
            @NonNull Operator operator,
            @NonNull ServiceClass serviceClass,
            @Nullable String primaryRouteId,
            @Nullable Integer usualDepartureMinuteOfDay,
            @Nullable String notes) {
        this.displayName = displayName;
        this.fleetOrRegNumber = fleetOrRegNumber;
        this.operator = operator;
        this.serviceClass = serviceClass;
        this.primaryRouteId = primaryRouteId;
        this.usualDepartureMinuteOfDay = usualDepartureMinuteOfDay;
        this.notes = notes;
    }
}
