package com.titandev.runtime.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.JourneyOutcome;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;

/**
 * Room entity representing a recorded or manually logged bus journey.
 *
 * <p>Timestamps for distinct journey events are stored separately:
 * button tap, boarding stand reached, actual boarding, observed route-origin departure,
 * inferred route-origin departure (midway join), and actual completion. Only actual observed
 * values are written to the "observed" fields; inferred values never overwrite them.</p>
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
                @Index("endStopId"),
                @Index("journeyStatus")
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

    /**
     * Segment start stop (the stop where recording started; boarding stop once known).
     */
    @NonNull
    public String startStopId;

    /**
     * Final destination stop of the recorded journey.
     */
    @NonNull
    public String endStopId;

    /**
     * Route's original starting stop, snapshotted independently of the boarding stop.
     */
    @Nullable
    public String routeOriginStopId;

    /**
     * Stop where the user actually boarded, when known.
     */
    @Nullable
    public String boardingStopId;

    @NonNull
    public JourneyStatus journeyStatus;

    /**
     * How the journey ended. Partial completed journeys use {@link JourneyOutcome#ALIGHTED_EARLY}.
     */
    @NonNull
    @ColumnInfo(defaultValue = "DESTINATION_REACHED")
    public JourneyOutcome journeyOutcome;

    /**
     * Stop where the rider actually got off for a partial journey, or null otherwise.
     * Never overwrites {@link #endStopId}, which keeps the route's planned destination.
     */
    @Nullable
    public String alightingStopId;

    /**
     * Actual time the rider got off at an intermediate stop, or null otherwise.
     */
    @Nullable
    public Long actualAlightingMillis;

    /**
     * Time the user tapped Start (actual).
     */
    public long requestedAtMillis;

    /**
     * Time the user reached the boarding stand (actual, when observed).
     */
    @Nullable
    public Long boardingStandReachedMillis;

    /**
     * Time the user actually boarded (actual, when observed).
     */
    @Nullable
    public Long actualBoardingMillis;

    /**
     * Actual observed departure time from the route origin, when available.
     */
    @Nullable
    public Long observedOriginDepartureMillis;

    /**
     * Estimated departure time from the route origin for midway joiners.
     * Never stored in {@link #observedOriginDepartureMillis}.
     */
    @Nullable
    public Long inferredOriginDepartureMillis;

    /**
     * Actual time the journey was completed (arrived at destination).
     */
    @Nullable
    public Long actualCompletionMillis;

    /**
     * Arrival at destination using the raw map baseline duration (no service scaling).
     */
    @Nullable
    public Long initialBaselineArrivalMillis;

    /**
     * Arrival at destination expected for the selected service class, preserved unchanged
     * after live ETA adjustments.
     */
    @Nullable
    public Long initialExpectedArrivalMillis;

    /**
     * Latest live predicted arrival at destination (updated as GPS evidence arrives).
     */
    @Nullable
    public Long livePredictedArrivalMillis;

    /**
     * Actual arrival at destination.
     */
    @Nullable
    public Long actualArrivalMillis;

    /**
     * Actual arrival minus initial expected arrival, in minutes (positive = late).
     */
    @Nullable
    public Integer arrivalDeviationMinutes;

    /**
     * Source or confidence basis of the latest prediction.
     */
    @NonNull
    public EtaEstimateSource predictionSource;

    /**
     * Confidence 0..1 for the latest prediction.
     */
    public double predictionConfidence;

    public int dayOfWeek;

    public long totalMovingSec;

    public long totalStopDwellSec;

    public long totalTrafficDelaySec;

    /**
     * Stationary halt time not explained by stop dwell or trustworthy traffic evidence.
     */
    @ColumnInfo(defaultValue = "0")
    public long totalUnexpectedHaltSec;

    /**
     * Sustained slow movement outside stop approach (GPS congestion estimate, not traffic).
     */
    @ColumnInfo(defaultValue = "0")
    public long totalSlowCongestionSec;

    public double avgSpeedKmh;

    public double topSpeedKmh;

    /**
     * Raw OSRM driving duration in seconds recorded for this route (map baseline input).
     */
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
            @Nullable String routeOriginStopId,
            @Nullable String boardingStopId,
            @NonNull JourneyStatus journeyStatus,
            long requestedAtMillis,
            @Nullable Long boardingStandReachedMillis,
            @Nullable Long actualBoardingMillis,
            @Nullable Long observedOriginDepartureMillis,
            @Nullable Long inferredOriginDepartureMillis,
            @Nullable Long actualCompletionMillis,
            @Nullable Long initialBaselineArrivalMillis,
            @Nullable Long initialExpectedArrivalMillis,
            @Nullable Long livePredictedArrivalMillis,
            @Nullable Long actualArrivalMillis,
            @Nullable Integer arrivalDeviationMinutes,
            @NonNull EtaEstimateSource predictionSource,
            double predictionConfidence,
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
        this.routeOriginStopId = routeOriginStopId;
        this.boardingStopId = boardingStopId;
        this.journeyStatus = journeyStatus;
        this.journeyOutcome = JourneyOutcome.DESTINATION_REACHED;
        this.alightingStopId = null;
        this.actualAlightingMillis = null;
        this.requestedAtMillis = requestedAtMillis;
        this.boardingStandReachedMillis = boardingStandReachedMillis;
        this.actualBoardingMillis = actualBoardingMillis;
        this.observedOriginDepartureMillis = observedOriginDepartureMillis;
        this.inferredOriginDepartureMillis = inferredOriginDepartureMillis;
        this.actualCompletionMillis = actualCompletionMillis;
        this.initialBaselineArrivalMillis = initialBaselineArrivalMillis;
        this.initialExpectedArrivalMillis = initialExpectedArrivalMillis;
        this.livePredictedArrivalMillis = livePredictedArrivalMillis;
        this.actualArrivalMillis = actualArrivalMillis;
        this.arrivalDeviationMinutes = arrivalDeviationMinutes;
        this.predictionSource = predictionSource;
        this.predictionConfidence = predictionConfidence;
        this.dayOfWeek = dayOfWeek;
        this.totalMovingSec = totalMovingSec;
        this.totalStopDwellSec = totalStopDwellSec;
        this.totalTrafficDelaySec = totalTrafficDelaySec;
        this.totalUnexpectedHaltSec = 0L;
        this.totalSlowCongestionSec = 0L;
        this.avgSpeedKmh = avgSpeedKmh;
        this.topSpeedKmh = topSpeedKmh;
        this.mapBaselineDurationSec = mapBaselineDurationSec;
        this.isManualEntry = isManualEntry;
        this.isSyntheticDebugData = isSyntheticDebugData;
    }

    @NonNull
    public JourneyStatus getEffectiveStatus() {
        return journeyStatus != null ? journeyStatus : JourneyStatus.INTERRUPTED;
    }

    public boolean isCompletedJourney() {
        return getEffectiveStatus() == JourneyStatus.COMPLETED;
    }

    @NonNull
    public JourneyOutcome getEffectiveOutcome() {
        if (journeyOutcome != null) {
            return journeyOutcome;
        }
        JourneyStatus status = getEffectiveStatus();
        if (status == JourneyStatus.CANCELLED) {
            return JourneyOutcome.CANCELLED;
        }
        if (status == JourneyStatus.INTERRUPTED) {
            return JourneyOutcome.INTERRUPTED;
        }
        return JourneyOutcome.DESTINATION_REACHED;
    }

    /**
     * True only for a completed partial journey ended at an intermediate stop.
     */
    public boolean isPartialJourney() {
        return getEffectiveStatus() == JourneyStatus.COMPLETED
                && getEffectiveOutcome() == JourneyOutcome.ALIGHTED_EARLY;
    }

    public long getCompletionTimeMillis() {
        return actualCompletionMillis != null && actualCompletionMillis > 0L
                ? actualCompletionMillis : 0L;
    }

    /**
     * Reference origin departure for baseline/ETA calculations: observed actual departure,
     * then inferred departure for midway joiners, then the button-press time as a fallback.
     */
    public long getOriginDepartureReferenceMillis() {
        if (observedOriginDepartureMillis != null && observedOriginDepartureMillis > 0L) {
            return observedOriginDepartureMillis;
        }
        if (inferredOriginDepartureMillis != null && inferredOriginDepartureMillis > 0L) {
            return inferredOriginDepartureMillis;
        }
        if (requestedAtMillis > 0L) {
            return requestedAtMillis;
        }
        if (actualBoardingMillis != null && actualBoardingMillis > 0L) {
            return actualBoardingMillis;
        }
        return boardingStandReachedMillis != null ? boardingStandReachedMillis : 0L;
    }

    /**
     * Start timestamp shown in summaries/history. Prefers observed origin departure, then
     * inferred origin departure, actual boarding, reached stand, and finally button press.
     */
    public long getDisplayStartMillis() {
        if (observedOriginDepartureMillis != null && observedOriginDepartureMillis > 0L) {
            return observedOriginDepartureMillis;
        }
        if (inferredOriginDepartureMillis != null && inferredOriginDepartureMillis > 0L) {
            return inferredOriginDepartureMillis;
        }
        if (actualBoardingMillis != null && actualBoardingMillis > 0L) {
            return actualBoardingMillis;
        }
        if (boardingStandReachedMillis != null && boardingStandReachedMillis > 0L) {
            return boardingStandReachedMillis;
        }
        return Math.max(0L, requestedAtMillis);
    }

    public long getEffectiveEndMillis() {
        long completion = getCompletionTimeMillis();
        if (completion > 0L) {
            return completion;
        }
        if (actualArrivalMillis != null && actualArrivalMillis > 0L) {
            return actualArrivalMillis;
        }
        return 0L;
    }
}
