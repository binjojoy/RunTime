package com.titandev.runtime.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;

/**
 * Join entity linking one bus/transport record to any number of saved routes.
 */
@Entity(
        tableName = "bus_routes",
        primaryKeys = {"busId", "routeId"},
        foreignKeys = {
                @ForeignKey(
                        entity = BusEntity.class,
                        parentColumns = "busId",
                        childColumns = "busId",
                        onDelete = ForeignKey.CASCADE),
                @ForeignKey(
                        entity = RouteEntity.class,
                        parentColumns = "routeId",
                        childColumns = "routeId",
                        onDelete = ForeignKey.CASCADE)
        },
        indices = {
                @Index("busId"),
                @Index("routeId")
        }
)
public class BusRouteEntity {

    public long busId;

    @NonNull
    public String routeId;

    public BusRouteEntity(long busId, @NonNull String routeId) {
        this.busId = busId;
        this.routeId = routeId;
    }
}
