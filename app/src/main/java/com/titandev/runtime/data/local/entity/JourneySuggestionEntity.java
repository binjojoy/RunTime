package com.titandev.runtime.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Local-only candidate bus journey produced by opt-in automatic detection.
 *
 * <p>A suggestion is not part of journey history until the user confirms it. Rejected and
 * dismissed suggestions stay out of history and ETA learning. Only the minimum evidence needed
 * to present and manage the candidate is stored.</p>
 */
@Entity(
        tableName = "journey_suggestions",
        foreignKeys = {
                @ForeignKey(
                        entity = RouteEntity.class,
                        parentColumns = "routeId",
                        childColumns = "routeId",
                        onDelete = ForeignKey.CASCADE),
                @ForeignKey(
                        entity = StopEntity.class,
                        parentColumns = "stopId",
                        childColumns = "originStopId",
                        onDelete = ForeignKey.CASCADE),
                @ForeignKey(
                        entity = StopEntity.class,
                        parentColumns = "stopId",
                        childColumns = "destinationStopId",
                        onDelete = ForeignKey.CASCADE)
        },
        indices = {
                @Index("routeId"),
                @Index("originStopId"),
                @Index("destinationStopId"),
                @Index("status")
        }
)
public class JourneySuggestionEntity {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_CONFIRMED = "CONFIRMED";
    public static final String STATUS_REJECTED = "REJECTED";
    public static final String STATUS_DISMISSED = "DISMISSED";

    @PrimaryKey(autoGenerate = true)
    public long suggestionId;

    @NonNull
    public String routeId;

    @NonNull
    public String originStopId;

    @NonNull
    public String destinationStopId;

    public long detectedStartMillis;

    public long detectedEndMillis;

    public long movingSec;

    public double avgSpeedKmh;

    public double maxSpeedKmh;

    public double confidence;

    public double onRouteFraction;

    public int sampleCount;

    @NonNull
    public String status;

    public long createdAtMillis;

    @Nullable
    public Long confirmedTripId;

    public JourneySuggestionEntity(
            @NonNull String routeId,
            @NonNull String originStopId,
            @NonNull String destinationStopId,
            long detectedStartMillis,
            long detectedEndMillis,
            long movingSec,
            double avgSpeedKmh,
            double maxSpeedKmh,
            double confidence,
            double onRouteFraction,
            int sampleCount,
            @NonNull String status,
            long createdAtMillis,
            @Nullable Long confirmedTripId) {
        this.routeId = routeId;
        this.originStopId = originStopId;
        this.destinationStopId = destinationStopId;
        this.detectedStartMillis = detectedStartMillis;
        this.detectedEndMillis = detectedEndMillis;
        this.movingSec = movingSec;
        this.avgSpeedKmh = avgSpeedKmh;
        this.maxSpeedKmh = maxSpeedKmh;
        this.confidence = confidence;
        this.onRouteFraction = onRouteFraction;
        this.sampleCount = sampleCount;
        this.status = status;
        this.createdAtMillis = createdAtMillis;
        this.confirmedTripId = confirmedTripId;
    }
}
