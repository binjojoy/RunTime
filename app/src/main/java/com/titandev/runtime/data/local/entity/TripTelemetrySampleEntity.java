package com.titandev.runtime.data.local.entity;

import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Lightweight sampled telemetry point for a trip, used later for journey analytics.
 * The tracking service samples at a reduced cadence rather than persisting every GPS fix.
 */
@Entity(
        tableName = "trip_telemetry_samples",
        foreignKeys = {
                @ForeignKey(
                        entity = TripEntity.class,
                        parentColumns = "tripId",
                        childColumns = "tripId",
                        onDelete = ForeignKey.CASCADE)
        },
        indices = {
                @Index("tripId"),
                @Index("timestampMillis")
        }
)
public class TripTelemetrySampleEntity {

    @PrimaryKey(autoGenerate = true)
    public long sampleId;

    public long tripId;

    public long timestampMillis;

    public double distanceAlongRouteKm;

    public double routeProgressFraction;

    public double speedKmh;

    @Nullable
    public Double locationAccuracyMeters;

    @Nullable
    public Double bearingDegrees;

    @Nullable
    public String nearestStopId;

    public int routeSegmentIndex;

    public TripTelemetrySampleEntity(
            long tripId,
            long timestampMillis,
            double distanceAlongRouteKm,
            double routeProgressFraction,
            double speedKmh,
            @Nullable Double locationAccuracyMeters,
            @Nullable Double bearingDegrees,
            @Nullable String nearestStopId,
            int routeSegmentIndex) {
        this.tripId = tripId;
        this.timestampMillis = timestampMillis;
        this.distanceAlongRouteKm = distanceAlongRouteKm;
        this.routeProgressFraction = routeProgressFraction;
        this.speedKmh = speedKmh;
        this.locationAccuracyMeters = locationAccuracyMeters;
        this.bearingDegrees = bearingDegrees;
        this.nearestStopId = nearestStopId;
        this.routeSegmentIndex = routeSegmentIndex;
    }
}
