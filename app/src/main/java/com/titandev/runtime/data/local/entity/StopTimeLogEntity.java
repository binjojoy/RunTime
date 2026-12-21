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
 * Initial expected predictions, map baselines, and live predictions are kept separate.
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

    /**
     * Initial expected reach for the selected service class (preserved, not overwritten by live updates).
     */
    public long predictedReachMillis;

    /**
     * Initial expected leave for the selected service class (preserved).
     */
    public long predictedLeaveMillis;

    /**
     * Initial raw map-baseline reach for this stop, when calculated.
     */
    @Nullable
    public Long initialBaselineReachMillis;

    /**
     * Latest live predicted reach for this stop, when updated from GPS evidence.
     */
    @Nullable
    public Long livePredictedReachMillis;

    /**
     * Latest live predicted leave for this stop, when updated from GPS evidence.
     */
    @Nullable
    public Long livePredictedLeaveMillis;

    public long actualReachMillis;

    public long actualLeaveMillis;

    public long segmentMovingSec;

    public long segmentTrafficDelaySec;

    @NonNull
    public HaltReason haltReason;

    @Nullable
    public String observedCellId;

    public boolean isManuallyEdited;

    /**
     * Label snapshot captured when the log was recorded, so later stop edits or route edits do
     * not rewrite historical trip labels. Null for legacy rows created before v4; readers fall
     * back to the live stop row for those rows.
     */
    @Nullable
    public String stopNameSnapshot;

    @Nullable
    public String stopCodeSnapshot;

    @Nullable
    public String stopTypeSnapshot;

    public StopTimeLogEntity(
            long tripId,
            @NonNull String stopId,
            long predictedReachMillis,
            long predictedLeaveMillis,
            @Nullable Long initialBaselineReachMillis,
            @Nullable Long livePredictedReachMillis,
            @Nullable Long livePredictedLeaveMillis,
            long actualReachMillis,
            long actualLeaveMillis,
            long segmentMovingSec,
            long segmentTrafficDelaySec,
            @NonNull HaltReason haltReason,
            @Nullable String observedCellId,
            boolean isManuallyEdited,
            @Nullable String stopNameSnapshot,
            @Nullable String stopCodeSnapshot,
            @Nullable String stopTypeSnapshot) {
        this.tripId = tripId;
        this.stopId = stopId;
        this.predictedReachMillis = predictedReachMillis;
        this.predictedLeaveMillis = predictedLeaveMillis;
        this.initialBaselineReachMillis = initialBaselineReachMillis;
        this.livePredictedReachMillis = livePredictedReachMillis;
        this.livePredictedLeaveMillis = livePredictedLeaveMillis;
        this.actualReachMillis = actualReachMillis;
        this.actualLeaveMillis = actualLeaveMillis;
        this.segmentMovingSec = segmentMovingSec;
        this.segmentTrafficDelaySec = segmentTrafficDelaySec;
        this.haltReason = haltReason;
        this.observedCellId = observedCellId;
        this.isManuallyEdited = isManuallyEdited;
        this.stopNameSnapshot = stopNameSnapshot;
        this.stopCodeSnapshot = stopCodeSnapshot;
        this.stopTypeSnapshot = stopTypeSnapshot;
    }
}
