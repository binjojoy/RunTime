package com.titandev.runtime.tracking;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.TripState;

/**
 * Static, context-free LiveData holder for live trip snapshots published by
 * {@link LiveTrackingService} and observed by {@code TimelineViewModel}.
 * Holds no Activity or Context references, so there is zero Activity leak risk.
 */
public final class TrackingSessionStore {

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
