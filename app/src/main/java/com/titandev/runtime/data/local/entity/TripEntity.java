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
 * Room entity representing a recorded or manually logged bus journey.
 */
@Entity(
        tableName = "trips",
        foreignKeys = {
                @ForeignKey(
                        entity = RouteEntity.class,
                        parentColumns = "routeId",
                        childColumns = "routeId",
                        onDelete = ForeignKey.CASCADE),
                @ForeignKey(
                        entity = BusEntity.class,
                        parentColumns = "busId",
                        childColumns = "busId",
                        onDelete = ForeignKey.SET_NULL),
                @ForeignKey(
                        entity = StopEntity.class,
                        parentColumns = "stopId",
                        childColumns = "startStopId",
                        onDelete = ForeignKey.RESTRICT),
                @ForeignKey(
                        entity = StopEntity.class,
                        parentColumns = "stopId",
                        childColumns = "endStopId",
                        onDelete = ForeignKey.RESTRICT)
        },
        indices = {
                @Index("routeId"),
                @Index("busId"),
                @Index("startStopId"),
                @Index("endStopId")
        }
)
public class TripEntity {

    @PrimaryKey(autoGenerate = true)
    public long tripId;

    @NonNull
    public String routeId;

    @Nullable
    public Long busId;

    @NonNull
    public Operator operator;

    @NonNull
    public ServiceClass serviceClass;

    @NonNull
    public String startStopId;

    @NonNull
    public String endStopId;

    public long startTimeMillis;

    public long endTimeMillis;

    public int dayOfWeek;

    public long totalMovingSec;

    public long totalStopDwellSec;

    public long totalTrafficDelaySec;

    public double avgSpeedKmh;

    public double topSpeedKmh;

    public long mapBaselineDurationSec;

    public boolean isManualEntry;

    public boolean isSyntheticDebugData;

    public TripEntity(
            @NonNull String routeId,
            @Nullable Long busId,
            @NonNull Operator operator,
            @NonNull ServiceClass serviceClass,
            @NonNull String startStopId,
            @NonNull String endStopId,
            long startTimeMillis,
            long endTimeMillis,
            int dayOfWeek,
            long totalMovingSec,
            long totalStopDwellSec,
            long totalTrafficDelaySec,
            double avgSpeedKmh,
            double topSpeedKmh,
            long mapBaselineDurationSec,
            boolean isManualEntry,
            boolean isSyntheticDebugData) {
        this.routeId = routeId;
        this.busId = busId;
        this.operator = operator;
        this.serviceClass = serviceClass;
        this.startStopId = startStopId;
        this.endStopId = endStopId;
        this.startTimeMillis = startTimeMillis;
        this.endTimeMillis = endTimeMillis;
        this.dayOfWeek = dayOfWeek;
        this.totalMovingSec = totalMovingSec;
        this.totalStopDwellSec = totalStopDwellSec;
        this.totalTrafficDelaySec = totalTrafficDelaySec;
        this.avgSpeedKmh = avgSpeedKmh;
        this.topSpeedKmh = topSpeedKmh;
        this.mapBaselineDurationSec = mapBaselineDurationSec;
        this.isManualEntry = isManualEntry;
        this.isSyntheticDebugData = isSyntheticDebugData;
    }
}
