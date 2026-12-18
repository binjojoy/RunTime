package com.titandev.runtime.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.titandev.runtime.domain.HaltReason;

/**
 * Room entity logging predicted vs actual reach/leave times at each stop of a trip.
 */
@Entity(
        tableName = "stop_time_logs",
        foreignKeys = {
                @ForeignKey(
                        entity = TripEntity.class,
                        parentColumns = "tripId",
                        childColumns = "tripId",
                        onDelete = ForeignKey.CASCADE),
                @ForeignKey(
                        entity = StopEntity.class,
                        parentColumns = "stopId",
                        childColumns = "stopId",
                        onDelete = ForeignKey.CASCADE)
        },
        indices = {
                @Index("tripId"),
                @Index("stopId")
        }
)
public class StopTimeLogEntity {

    @PrimaryKey(autoGenerate = true)
    public long logId;

    public long tripId;

    @NonNull
    public String stopId;

    public long predictedReachMillis;

    public long predictedLeaveMillis;

    public long actualReachMillis;

    public long actualLeaveMillis;

    public long segmentMovingSec;

    public long segmentTrafficDelaySec;

    @NonNull
    public HaltReason haltReason;

    @Nullable
    public String observedCellId;

    public boolean isManuallyEdited;

    public StopTimeLogEntity(
            long tripId,
            @NonNull String stopId,
            long predictedReachMillis,
            long predictedLeaveMillis,
            long actualReachMillis,
            long actualLeaveMillis,
            long segmentMovingSec,
            long segmentTrafficDelaySec,
            @NonNull HaltReason haltReason,
            @Nullable String observedCellId,
            boolean isManuallyEdited) {
        this.tripId = tripId;
        this.stopId = stopId;
        this.predictedReachMillis = predictedReachMillis;
        this.predictedLeaveMillis = predictedLeaveMillis;
        this.actualReachMillis = actualReachMillis;
        this.actualLeaveMillis = actualLeaveMillis;
        this.segmentMovingSec = segmentMovingSec;
        this.segmentTrafficDelaySec = segmentTrafficDelaySec;
        this.haltReason = haltReason;
        this.observedCellId = observedCellId;
        this.isManuallyEdited = isManuallyEdited;
    }
}
