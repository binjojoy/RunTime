package com.titandev.runtime.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Room entity representing a corridor route between an origin stop and destination stop.
 */
@Entity(
        tableName = "routes",
        foreignKeys = {
                @ForeignKey(
                        entity = StopEntity.class,
                        parentColumns = "stopId",
                        childColumns = "originStopId",
                        onDelete = ForeignKey.RESTRICT),
                @ForeignKey(
                        entity = StopEntity.class,
                        parentColumns = "stopId",
                        childColumns = "destinationStopId",
                        onDelete = ForeignKey.RESTRICT)
        },
        indices = {
                @Index("originStopId"),
                @Index("destinationStopId")
        }
)
public class RouteEntity {

    @PrimaryKey
    @NonNull
    public String routeId;

    @NonNull
    public String routeName;

    @NonNull
    public String originStopId;

    @NonNull
    public String destinationStopId;

    public double totalDistanceKm;

    /**
     * Raw OSRM driving duration in seconds (map baseline input), not a bus journey ETA.
     * Service-class estimates are derived from it through {@code ServiceClassProfile}.
     */
    public long mapBaselineDurationSec;

    @Nullable
    public String routePolylineEncoded;

    @NonNull
    public String mapProviderSource;

    public long lastSyncedMillis;

    public RouteEntity(
            @NonNull String routeId,
            @NonNull String routeName,
            @NonNull String originStopId,
            @NonNull String destinationStopId,
            double totalDistanceKm,
            long mapBaselineDurationSec,
            @Nullable String routePolylineEncoded,
            @NonNull String mapProviderSource,
            long lastSyncedMillis) {
        this.routeId = routeId;
        this.routeName = routeName;
        this.originStopId = originStopId;
        this.destinationStopId = destinationStopId;
        this.totalDistanceKm = totalDistanceKm;
        this.mapBaselineDurationSec = mapBaselineDurationSec;
        this.routePolylineEncoded = routePolylineEncoded;
        this.mapProviderSource = mapProviderSource;
        this.lastSyncedMillis = lastSyncedMillis;
    }
}
