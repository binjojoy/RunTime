package com.titandev.runtime.tracking;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.StopProgressStatus;
import com.titandev.runtime.domain.TrackingQuality;
import com.titandev.runtime.domain.TripState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Static, context-free LiveData holder for live trip snapshots published by
 * {@link LiveTrackingService} and observed by {@code TimelineViewModel}.
 * Holds no Activity or Context references, so there is zero Activity leak risk.
 */
public final class TrackingSessionStore {

    /**
     * Per-stop live/baseline snapshot built only from accepted fixes and mapped stops.
     */
    public static final class LiveStopSnapshot {
        public final int stopIndex;
        @NonNull
        public final String stopId;
        @NonNull
        public final StopProgressStatus status;
        public final long baselineReachMillis;
        public final long baselineLeaveMillis;
        public final long liveReachMillis;
        public final long liveLeaveMillis;
        public final boolean hasObservedReach;
        public final boolean hasObservedLeave;
        public final boolean passageInferred;
        @NonNull
        public final EtaEstimateSource source;
        public final double confidence;

        public LiveStopSnapshot(
                int stopIndex,
                @NonNull String stopId,
                @NonNull StopProgressStatus status,
                long baselineReachMillis,
                long baselineLeaveMillis,
                long liveReachMillis,
                long liveLeaveMillis,
                boolean hasObservedReach,
                boolean hasObservedLeave,
                boolean passageInferred) {
            this(stopIndex, stopId, status, baselineReachMillis, baselineLeaveMillis,
                    liveReachMillis, liveLeaveMillis, hasObservedReach, hasObservedLeave,
                    passageInferred, EtaEstimateSource.UNAVAILABLE, 0.0);
        }

        public LiveStopSnapshot(
                int stopIndex,
                @NonNull String stopId,
                @NonNull StopProgressStatus status,
                long baselineReachMillis,
                long baselineLeaveMillis,
                long liveReachMillis,
                long liveLeaveMillis,
                boolean hasObservedReach,
                boolean hasObservedLeave,
                boolean passageInferred,
                @NonNull EtaEstimateSource source,
                double confidence) {
            this.stopIndex = stopIndex;
            this.stopId = stopId;
            this.status = status;
            this.baselineReachMillis = baselineReachMillis;
            this.baselineLeaveMillis = baselineLeaveMillis;
            this.liveReachMillis = liveReachMillis;
            this.liveLeaveMillis = liveLeaveMillis;
            this.hasObservedReach = hasObservedReach;
            this.hasObservedLeave = hasObservedLeave;
            this.passageInferred = passageInferred;
            this.source = source != null ? source : EtaEstimateSource.UNAVAILABLE;
            this.confidence = Math.max(0.0, Math.min(1.0,
                    Double.isFinite(confidence) ? confidence : 0.0));
        }
    }

    /**
     * Immutable telemetry snapshot emitted by the tracking service.
     */
    public static final class LiveSnapshot {
        @Nullable
        public final String routeId;
        public final boolean isTracking;
        public final boolean isPaused;
        @NonNull
        public final TripState tripState;
        public final double speedKmh;
        public final int currentStopIndex;
        public final long accumulatedDelaySec;
        public final long movingSec;
        public final long dwellSec;
        public final long trafficSec;
        public final long currentHaltDurationSec;
        public final boolean stationaryWarningActive;
        @NonNull
        public final HaltReason activeHaltReason;
        public final boolean offRoute;
        public final double topSpeedKmh;
        public final double distanceKm;
        public final long tripId;
        @NonNull
        public final JourneyStatus journeyStatus;
        public final boolean finalized;
        public final long timestampMillis;
        /**
         * Explicit verification/cancellation notice for the timeline (empty when none).
         */
        @NonNull
        public final String noticeMessage;
        /**
         * Actual/inferred route-origin departure anchor for ETA display, or 0 before confirmation.
         */
        public final long originDepartureAnchorMillis;
        /**
         * Initial trip request timestamp. Used as the immutable baseline anchor so the initial
         * baseline does not move with observed departure or app reopen. 0 for legacy snapshots.
         */
        public long requestedAtMillis;

        /**
         * Last accepted device position for the live session, or NaN when no accepted fix exists.
         * Not persisted across process death; the recovery subsystem keeps its own checkpoint.
         */
        public double currentLatitude = Double.NaN;
        public double currentLongitude = Double.NaN;
        public long currentLocationTimestampMillis = 0L;

        // Extended live snapshot fields (Fix 6).
        public final double distanceAlongRouteKm;
        public final double progressFraction;
        public final double distanceTravelledMeters;
        public final double remainingDistanceMeters;
        public final double distanceToNextStopMeters;
        public final double bearingDegrees;
        @Nullable
        public final String currentStopId;
        @Nullable
        public final String nextStopId;
        @NonNull
        public final TrackingQuality trackingQuality;
        public final boolean arrivalConfirmationPending;
        public final long unexpectedHaltSec;
        public final long slowCongestionSec;
        @NonNull
        public final List<LiveStopSnapshot> stops;
        /** Android location availability signal (false while GPS provider reports unavailable). */
        public final boolean gpsAvailable;
        /** Last accepted GPS fix accuracy in metres, or NaN when none is available. */
        public final double gpsAccuracyMeters;
        /** True when this session is an explicitly started developer GPS simulation. */
        public final boolean simulated;
        /**
         * True only while the simulated GPS feed is actually running. Separate from
         * {@link #simulated}, which remains the permanent synthetic-trip marker after completion
         * or cancellation.
         */
        public final boolean simulationFeedActive;
        /** True while Stop Trip waits for the rider's alighting / stop-without-alighting choice. */
        public final boolean stopConfirmationPending;
        /** True when the pending choice names a verified intermediate stop as alighting stop. */
        public final boolean stopConfirmationAlightingCandidate;
        @Nullable
        public final String pendingAlightStopId;
        @Nullable
        public final String pendingAlightStopName;

        public LiveSnapshot(
                @Nullable String routeId,
                boolean isTracking,
                boolean isPaused,
                @NonNull TripState tripState,
                double speedKmh,
                int currentStopIndex,
                long accumulatedDelaySec,
                long movingSec,
                long dwellSec,
                long trafficSec,
                long currentHaltDurationSec,
                boolean stationaryWarningActive,
                @NonNull HaltReason activeHaltReason,
                boolean offRoute,
                double topSpeedKmh,
                double distanceKm,
                long tripId,
                @NonNull JourneyStatus journeyStatus,
                boolean finalized,
                long timestampMillis,
                @NonNull String noticeMessage,
                long originDepartureAnchorMillis,
                double distanceAlongRouteKm,
                double progressFraction,
                double distanceTravelledMeters,
                double remainingDistanceMeters,
                double distanceToNextStopMeters,
                double bearingDegrees,
                @Nullable String currentStopId,
                @Nullable String nextStopId,
                @NonNull TrackingQuality trackingQuality,
                boolean arrivalConfirmationPending,
                long unexpectedHaltSec,
                long slowCongestionSec,
                @Nullable List<LiveStopSnapshot> stops) {
            this(routeId, isTracking, isPaused, tripState, speedKmh, currentStopIndex,
                    accumulatedDelaySec, movingSec, dwellSec, trafficSec, currentHaltDurationSec,
                    stationaryWarningActive, activeHaltReason, offRoute, topSpeedKmh, distanceKm,
                    tripId, journeyStatus, finalized, timestampMillis, noticeMessage,
                    originDepartureAnchorMillis, distanceAlongRouteKm, progressFraction,
                    distanceTravelledMeters, remainingDistanceMeters, distanceToNextStopMeters,
                    bearingDegrees, currentStopId, nextStopId, trackingQuality,
                    arrivalConfirmationPending, unexpectedHaltSec, slowCongestionSec, stops,
                    true, Double.NaN, false);
        }

        public LiveSnapshot(
                @Nullable String routeId,
                boolean isTracking,
                boolean isPaused,
                @NonNull TripState tripState,
                double speedKmh,
                int currentStopIndex,
                long accumulatedDelaySec,
                long movingSec,
                long dwellSec,
                long trafficSec,
                long currentHaltDurationSec,
                boolean stationaryWarningActive,
                @NonNull HaltReason activeHaltReason,
                boolean offRoute,
                double topSpeedKmh,
                double distanceKm,
                long tripId,
                @NonNull JourneyStatus journeyStatus,
                boolean finalized,
                long timestampMillis,
                @NonNull String noticeMessage,
                long originDepartureAnchorMillis,
                double distanceAlongRouteKm,
                double progressFraction,
                double distanceTravelledMeters,
                double remainingDistanceMeters,
                double distanceToNextStopMeters,
                double bearingDegrees,
                @Nullable String currentStopId,
                @Nullable String nextStopId,
                @NonNull TrackingQuality trackingQuality,
                boolean arrivalConfirmationPending,
                long unexpectedHaltSec,
                long slowCongestionSec,
                @Nullable List<LiveStopSnapshot> stops,
                boolean gpsAvailable,
                double gpsAccuracyMeters,
                boolean simulated) {
            this(routeId, isTracking, isPaused, tripState, speedKmh, currentStopIndex,
                    accumulatedDelaySec, movingSec, dwellSec, trafficSec, currentHaltDurationSec,
                    stationaryWarningActive, activeHaltReason, offRoute, topSpeedKmh, distanceKm,
                    tripId, journeyStatus, finalized, timestampMillis, noticeMessage,
                    originDepartureAnchorMillis, distanceAlongRouteKm, progressFraction,
                    distanceTravelledMeters, remainingDistanceMeters, distanceToNextStopMeters,
                    bearingDegrees, currentStopId, nextStopId, trackingQuality,
                    arrivalConfirmationPending, unexpectedHaltSec, slowCongestionSec, stops,
                    gpsAvailable, gpsAccuracyMeters, simulated, simulated && !finalized);
        }

        public LiveSnapshot(
                @Nullable String routeId,
                boolean isTracking,
                boolean isPaused,
                @NonNull TripState tripState,
                double speedKmh,
                int currentStopIndex,
                long accumulatedDelaySec,
                long movingSec,
                long dwellSec,
                long trafficSec,
                long currentHaltDurationSec,
                boolean stationaryWarningActive,
                @NonNull HaltReason activeHaltReason,
                boolean offRoute,
                double topSpeedKmh,
                double distanceKm,
                long tripId,
                @NonNull JourneyStatus journeyStatus,
                boolean finalized,
                long timestampMillis,
                @NonNull String noticeMessage,
                long originDepartureAnchorMillis,
                double distanceAlongRouteKm,
                double progressFraction,
                double distanceTravelledMeters,
                double remainingDistanceMeters,
                double distanceToNextStopMeters,
                double bearingDegrees,
                @Nullable String currentStopId,
                @Nullable String nextStopId,
                @NonNull TrackingQuality trackingQuality,
                boolean arrivalConfirmationPending,
                long unexpectedHaltSec,
                long slowCongestionSec,
                @Nullable List<LiveStopSnapshot> stops,
                boolean gpsAvailable,
                double gpsAccuracyMeters,
                boolean simulated,
                boolean simulationFeedActive) {
            this(routeId, isTracking, isPaused, tripState, speedKmh, currentStopIndex,
                    accumulatedDelaySec, movingSec, dwellSec, trafficSec, currentHaltDurationSec,
                    stationaryWarningActive, activeHaltReason, offRoute, topSpeedKmh, distanceKm,
                    tripId, journeyStatus, finalized, timestampMillis, noticeMessage,
                    originDepartureAnchorMillis, distanceAlongRouteKm, progressFraction,
                    distanceTravelledMeters, remainingDistanceMeters, distanceToNextStopMeters,
                    bearingDegrees, currentStopId, nextStopId, trackingQuality,
                    arrivalConfirmationPending, unexpectedHaltSec, slowCongestionSec, stops,
                    gpsAvailable, gpsAccuracyMeters, simulated, simulationFeedActive,
                    false, false, null, null);
        }

        public LiveSnapshot(
                @Nullable String routeId,
                boolean isTracking,
                boolean isPaused,
                @NonNull TripState tripState,
                double speedKmh,
                int currentStopIndex,
                long accumulatedDelaySec,
                long movingSec,
                long dwellSec,
                long trafficSec,
                long currentHaltDurationSec,
                boolean stationaryWarningActive,
                @NonNull HaltReason activeHaltReason,
                boolean offRoute,
                double topSpeedKmh,
                double distanceKm,
                long tripId,
                @NonNull JourneyStatus journeyStatus,
                boolean finalized,
                long timestampMillis,
                @NonNull String noticeMessage,
                long originDepartureAnchorMillis,
                double distanceAlongRouteKm,
                double progressFraction,
                double distanceTravelledMeters,
                double remainingDistanceMeters,
                double distanceToNextStopMeters,
                double bearingDegrees,
                @Nullable String currentStopId,
                @Nullable String nextStopId,
                @NonNull TrackingQuality trackingQuality,
                boolean arrivalConfirmationPending,
                long unexpectedHaltSec,
                long slowCongestionSec,
                @Nullable List<LiveStopSnapshot> stops,
                boolean gpsAvailable,
                double gpsAccuracyMeters,
                boolean simulated,
                boolean simulationFeedActive,
                boolean stopConfirmationPending,
                boolean stopConfirmationAlightingCandidate,
                @Nullable String pendingAlightStopId,
                @Nullable String pendingAlightStopName) {
            this.routeId = routeId;
            this.isTracking = isTracking;
            this.isPaused = isPaused;
            this.tripState = tripState;
            this.speedKmh = speedKmh;
            this.currentStopIndex = currentStopIndex;
            this.accumulatedDelaySec = accumulatedDelaySec;
            this.movingSec = movingSec;
            this.dwellSec = dwellSec;
            this.trafficSec = trafficSec;
            this.currentHaltDurationSec = currentHaltDurationSec;
            this.stationaryWarningActive = stationaryWarningActive;
            this.activeHaltReason = activeHaltReason;
            this.offRoute = offRoute;
            this.topSpeedKmh = topSpeedKmh;
            this.distanceKm = distanceKm;
            this.tripId = tripId;
            this.journeyStatus = journeyStatus;
            this.finalized = finalized;
            this.timestampMillis = timestampMillis;
            this.noticeMessage = noticeMessage;
            this.originDepartureAnchorMillis = originDepartureAnchorMillis;
            this.distanceAlongRouteKm = distanceAlongRouteKm;
            this.progressFraction = progressFraction;
            this.distanceTravelledMeters = distanceTravelledMeters;
            this.remainingDistanceMeters = remainingDistanceMeters;
            this.distanceToNextStopMeters = distanceToNextStopMeters;
            this.bearingDegrees = bearingDegrees;
            this.currentStopId = currentStopId;
            this.nextStopId = nextStopId;
            this.trackingQuality = trackingQuality;
            this.arrivalConfirmationPending = arrivalConfirmationPending;
            this.unexpectedHaltSec = unexpectedHaltSec;
            this.slowCongestionSec = slowCongestionSec;
            this.stops = stops != null
                    ? Collections.unmodifiableList(new ArrayList<>(stops))
                    : Collections.<LiveStopSnapshot>emptyList();
            this.gpsAvailable = gpsAvailable;
            this.gpsAccuracyMeters = gpsAccuracyMeters;
            this.simulated = simulated;
            this.simulationFeedActive = simulationFeedActive && simulated;
            this.stopConfirmationPending = stopConfirmationPending;
            this.stopConfirmationAlightingCandidate = stopConfirmationPending
                    && stopConfirmationAlightingCandidate
                    && pendingAlightStopId != null
                    && !pendingAlightStopId.trim().isEmpty();
            this.pendingAlightStopId = this.stopConfirmationAlightingCandidate
                    ? pendingAlightStopId : null;
            this.pendingAlightStopName = this.stopConfirmationAlightingCandidate
                    ? pendingAlightStopName : null;
        }

        public LiveSnapshot(
                @Nullable String routeId,
                boolean isTracking,
                boolean isPaused,
                @NonNull TripState tripState,
                double speedKmh,
                int currentStopIndex,
                long accumulatedDelaySec,
                long movingSec,
                long dwellSec,
                long trafficSec,
                long currentHaltDurationSec,
                boolean stationaryWarningActive,
                @NonNull HaltReason activeHaltReason,
                boolean offRoute,
                double topSpeedKmh,
                double distanceKm,
                long tripId,
                @NonNull JourneyStatus journeyStatus,
                boolean finalized,
                long timestampMillis,
                @NonNull String noticeMessage,
                long originDepartureAnchorMillis) {
            this(routeId, isTracking, isPaused, tripState, speedKmh, currentStopIndex,
                    accumulatedDelaySec, movingSec, dwellSec, trafficSec, currentHaltDurationSec,
                    stationaryWarningActive, activeHaltReason, offRoute, topSpeedKmh, distanceKm,
                    tripId, journeyStatus, finalized, timestampMillis, noticeMessage,
                    originDepartureAnchorMillis,
                    0.0, 0.0, 0.0, 0.0, Double.NaN, Double.NaN,
                    null, null,
                    offRoute ? TrackingQuality.OFF_ROUTE : TrackingQuality.OK,
                    false, 0L, 0L, Collections.<LiveStopSnapshot>emptyList());
        }

        public LiveSnapshot(
                @Nullable String routeId,
                boolean isTracking,
                boolean isPaused,
                @NonNull TripState tripState,
                double speedKmh,
                int currentStopIndex,
                long accumulatedDelaySec,
                long movingSec,
                long dwellSec,
                long trafficSec,
                long currentHaltDurationSec,
                boolean stationaryWarningActive,
                @NonNull HaltReason activeHaltReason,
                boolean offRoute,
                double topSpeedKmh,
                double distanceKm,
                long tripId,
                @NonNull JourneyStatus journeyStatus,
                boolean finalized,
                long timestampMillis) {
            this(routeId, isTracking, isPaused, tripState, speedKmh, currentStopIndex,
                    accumulatedDelaySec, movingSec, dwellSec, trafficSec, currentHaltDurationSec,
                    stationaryWarningActive, activeHaltReason, offRoute, topSpeedKmh, distanceKm,
                    tripId, journeyStatus, finalized, timestampMillis, "", 0L);
        }
    }

    private static final MutableLiveData<LiveSnapshot> LIVE_SNAPSHOT = new MutableLiveData<>();

    private TrackingSessionStore() {
    }

    /**
     * Observable stream of live snapshots. Safe to observe forever and remove in ViewModel.onCleared().
     */
    @NonNull
    public static LiveData<LiveSnapshot> getLiveSnapshot() {
        return LIVE_SNAPSHOT;
    }

    @Nullable
    public static LiveSnapshot getCurrentSnapshot() {
        return LIVE_SNAPSHOT.getValue();
    }

    /**
     * Publishes a snapshot from any thread. Callers never pass a Context.
     */
    public static void publish(@NonNull LiveSnapshot snapshot) {
        LIVE_SNAPSHOT.postValue(snapshot);
    }
}
