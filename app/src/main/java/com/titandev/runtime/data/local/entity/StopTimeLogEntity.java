package com.titandev.runtime.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Ignore;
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

    /**
     * Confirmed traffic delay in the preceding segment. Only backed by trustworthy external
     * traffic evidence; GPS-only estimates are never written here.
     */
    public long segmentTrafficDelaySec;

    /**
     * Observed delay estimate for the preceding segment compared with the expected baseline.
     */
    @ColumnInfo(defaultValue = "0")
    public long segmentDelayEstimateSec;

    /**
     * Stationary halt time in the preceding segment that was not explained by stop dwell.
     */
    @ColumnInfo(defaultValue = "0")
    public long segmentUnexpectedHaltSec;

    /**
     * Dwell duration at this stop in seconds (actual leave - actual reach when closed).
     */
    @ColumnInfo(defaultValue = "0")
    public long dwellSec;

    @NonNull
    public HaltReason haltReason;

    @Nullable
    public String observedCellId;

    public boolean isManuallyEdited;

    /**
     * True when this stop was not directly observed (GPS jump/skipped stop) and its passage
     * was inferred from surrounding accepted route progress. Timing is then estimated and
     * never treated as observed evidence.
     */
    @ColumnInfo(defaultValue = "0")
    public boolean isPassageInferred;

    /**
     * Timing provenance: OBSERVED, INFERRED_PASSAGE, MIXED or MANUAL. Null for legacy rows.
     */
    @Nullable
    public String timingSource;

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

    /**
     * Trip-scoped coordinate correction for this stop log only. These columns never modify the
     * shared {@code stops} row and are read only by historical detail/export views, never by
     * live routing, matching or projection. Null for logs without a manual location correction.
     */
    @Nullable
    public Double correctedLatitude;

    @Nullable
    public Double correctedLongitude;

    @Ignore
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
        this(tripId, stopId, predictedReachMillis, predictedLeaveMillis,
                initialBaselineReachMillis, livePredictedReachMillis, livePredictedLeaveMillis,
                actualReachMillis, actualLeaveMillis, segmentMovingSec, segmentTrafficDelaySec,
                0L, 0L, 0L, haltReason, observedCellId, isManuallyEdited, false,
                isManuallyEdited ? "MANUAL" : "OBSERVED",
                stopNameSnapshot, stopCodeSnapshot, stopTypeSnapshot);
    }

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
            long segmentDelayEstimateSec,
            long segmentUnexpectedHaltSec,
            long dwellSec,
            @NonNull HaltReason haltReason,
            @Nullable String observedCellId,
            boolean isManuallyEdited,
            boolean isPassageInferred,
            @Nullable String timingSource,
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
        this.segmentDelayEstimateSec = segmentDelayEstimateSec;
        this.segmentUnexpectedHaltSec = segmentUnexpectedHaltSec;
        this.dwellSec = dwellSec;
        this.haltReason = haltReason;
        this.observedCellId = observedCellId;
        this.isManuallyEdited = isManuallyEdited;
        this.isPassageInferred = isPassageInferred;
        this.timingSource = timingSource;
        this.stopNameSnapshot = stopNameSnapshot;
        this.stopCodeSnapshot = stopCodeSnapshot;
        this.stopTypeSnapshot = stopTypeSnapshot;
    }
}
