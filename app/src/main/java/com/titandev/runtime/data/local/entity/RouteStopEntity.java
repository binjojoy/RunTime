package com.titandev.runtime.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;

/**
 * Join entity linking ordered stops to a corridor route.
 */
@Entity(
        tableName = "route_stops",
        primaryKeys = {"routeId", "stopId"},
        foreignKeys = {
                @ForeignKey(
                        entity = RouteEntity.class,
                        parentColumns = "routeId",
                        childColumns = "routeId",
                        onDelete = ForeignKey.CASCADE),
                @ForeignKey(
                        entity = StopEntity.class,
                        parentColumns = "stopId",
                        childColumns = "stopId",
                        onDelete = ForeignKey.CASCADE)
        },
        indices = {
                @Index("routeId"),
                @Index("stopId")
        }
)
public class RouteStopEntity {

    @NonNull
    public String routeId;

    @NonNull
    public String stopId;

    public int sequenceOrder;

    public double distanceFromOriginKm;

    /**
     * Raw OSRM driving duration offset from the route origin in seconds (map baseline input).
     * Never shown directly as an expected bus arrival time.
     */
    public long mapBaselineOffsetSec;

    public boolean isMainStop;

    public RouteStopEntity(
            @NonNull String routeId,
            @NonNull String stopId,
            int sequenceOrder,
            double distanceFromOriginKm,
            long mapBaselineOffsetSec,
            boolean isMainStop) {
        this.routeId = routeId;
        this.stopId = stopId;
        this.sequenceOrder = sequenceOrder;
        this.distanceFromOriginKm = distanceFromOriginKm;
        this.mapBaselineOffsetSec = mapBaselineOffsetSec;
        this.isMainStop = isMainStop;
    }
}
