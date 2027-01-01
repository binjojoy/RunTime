package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Pure-Java decision used when the rider explicitly taps Stop Trip during an active session.
 *
 * <p>A named intermediate stop is proposed only when the latest accepted fix is healthy, lies
 * within the configured stop radius of a mapped route stop with an active stop log, route
 * progress places that stop strictly between boarding and the planned destination, and the
 * time-aware analyzer shows stationary/halt evidence at that stop. Otherwise the caller must
 * ask only whether to stop recording without naming or fabricating an alighting stop.</p>
 */
public final class StopAlightDecision {

    public enum Mode {
        CONFIRM_ALIGHTING,
        STOP_WITHOUT_ALIGHTING
    }

    public enum Reason {
        MATCHED_INTERMEDIATE_STOP,
        SESSION_UNAVAILABLE,
        NOT_ACTIVE,
        PAUSED,
        FINALIZING,
        GPS_UNAVAILABLE,
        POOR_ACCURACY,
        OFF_ROUTE,
        NO_MATCHED_STOP,
        NOT_WITHIN_STOP_RADIUS,
        STOP_NOT_MAPPED,
        NOT_AT_ACTIVE_STOP_LOG,
        NOT_INTERMEDIATE_ROUTE_PROGRESS,
        NO_STATIONARY_HALT_EVIDENCE
    }

    /**
     * Inputs captured from the live tracking session at the moment Stop Trip is requested.
     */
    public static final class Input {
        public boolean sessionActive = true;
        @Nullable
        public JourneyStatus journeyStatus = JourneyStatus.ACTIVE;
        public boolean paused;
        public boolean finalizing;
        public boolean gpsAvailable;
        @Nullable
        public TrackingQuality trackingQuality = TrackingQuality.OK;
        public double accuracyMeters = Double.NaN;
        public boolean offRoute;

        public int stopCount;
        public int matchedStopIndex = -1;
        public double distanceToMatchedStopMeters = Double.NaN;
        public double stopRadiusMeters;
        public boolean matchedStopHasCoordinates;
        @Nullable
        public String matchedStopCoordinateStatus;
        public int insideStopIndex = -1;
        public int activeStopLogStopIndex = -1;
        public int boardingStopIndex = -1;
        public int lastReachedStopIndex = -1;

        public double speedKmh;
        @Nullable
        public TripState analyzerState;
        public long currentHaltDurationSec;
        public boolean stationaryWarningActive;
        @Nullable
        public HaltReason activeHaltReason = HaltReason.NONE;
        @Nullable
        public HaltReason lastObservedHaltAtStop = HaltReason.NONE;
    }

    public static final class Result {
        @NonNull
        public final Mode mode;
        public final int stopIndex;
        @NonNull
        public final Reason reason;

        private Result(@NonNull Mode mode, int stopIndex, @NonNull Reason reason) {
            this.mode = mode;
            this.stopIndex = stopIndex;
            this.reason = reason;
        }

        public boolean confirmsAlighting() {
            return mode == Mode.CONFIRM_ALIGHTING;
        }
    }

    private StopAlightDecision() {
    }

    @NonNull
    public static Result evaluate(@Nullable Input input) {
        if (input == null || !input.sessionActive) {
            return stopWithout(Reason.SESSION_UNAVAILABLE);
        }
        if (input.finalizing) {
            return stopWithout(Reason.FINALIZING);
        }
        if (input.paused) {
            return stopWithout(Reason.PAUSED);
        }
        if (input.journeyStatus != JourneyStatus.ACTIVE) {
            return stopWithout(Reason.NOT_ACTIVE);
        }
        if (!input.gpsAvailable || input.trackingQuality != TrackingQuality.OK) {
            return stopWithout(Reason.GPS_UNAVAILABLE);
        }
        if (input.offRoute) {
            return stopWithout(Reason.OFF_ROUTE);
        }
        if (!Double.isFinite(input.accuracyMeters)
                || input.accuracyMeters <= 0.0
                || input.accuracyMeters > BoardingVerifier.MAX_ACCURACY_METERS) {
            return stopWithout(Reason.POOR_ACCURACY);
        }
        int stopIndex = input.matchedStopIndex;
        if (stopIndex < 0 || stopIndex >= input.stopCount) {
            return stopWithout(Reason.NO_MATCHED_STOP);
        }
        StopCoordinatePolicy.Quality stopQuality =
                StopCoordinatePolicy.classifyStatus(input.matchedStopCoordinateStatus);
        if (!input.matchedStopHasCoordinates
                || !StopCoordinatePolicy.isQualityMatchable(input.matchedStopCoordinateStatus)) {
            return stopWithout(Reason.STOP_NOT_MAPPED);
        }
        double effectiveRadius = StopCoordinatePolicy.matchRadiusMeters(
                stopQuality, input.stopRadiusMeters);
        if (!Double.isFinite(input.distanceToMatchedStopMeters)
                || effectiveRadius <= 0.0
                || input.distanceToMatchedStopMeters > effectiveRadius) {
            return stopWithout(Reason.NOT_WITHIN_STOP_RADIUS);
        }
        if (input.insideStopIndex != stopIndex
                || input.activeStopLogStopIndex != stopIndex) {
            return stopWithout(Reason.NOT_AT_ACTIVE_STOP_LOG);
        }
        if (stopIndex <= 0 || stopIndex >= input.stopCount - 1) {
            return stopWithout(Reason.NOT_INTERMEDIATE_ROUTE_PROGRESS);
        }
        if (input.boardingStopIndex >= 0 && stopIndex <= input.boardingStopIndex) {
            return stopWithout(Reason.NOT_INTERMEDIATE_ROUTE_PROGRESS);
        }
        if (input.lastReachedStopIndex > stopIndex) {
            return stopWithout(Reason.NOT_INTERMEDIATE_ROUTE_PROGRESS);
        }
        if (!hasStationaryHaltEvidence(input)) {
            return stopWithout(Reason.NO_STATIONARY_HALT_EVIDENCE);
        }
        return new Result(Mode.CONFIRM_ALIGHTING, stopIndex, Reason.MATCHED_INTERMEDIATE_STOP);
    }

    private static boolean hasStationaryHaltEvidence(@NonNull Input input) {
        if (!Double.isFinite(input.speedKmh)
                || input.speedKmh > TrafficAndHaltAnalyzer.STATIONARY_SPEED_THRESHOLD_KMH) {
            return false;
        }
        if (input.analyzerState == TripState.BOARDING_DWELL
                || input.analyzerState == TripState.TRAFFIC_BLOCK
                || input.analyzerState == TripState.UNEXPECTED_HALT) {
            return input.currentHaltDurationSec > 0L
                    || input.stationaryWarningActive
                    || (input.activeHaltReason != null
                    && input.activeHaltReason != HaltReason.NONE);
        }
        if (input.stationaryWarningActive) {
            return true;
        }
        if (input.activeHaltReason != null && input.activeHaltReason != HaltReason.NONE) {
            return input.currentHaltDurationSec > 0L;
        }
        if (input.lastObservedHaltAtStop != null
                && input.lastObservedHaltAtStop != HaltReason.NONE) {
            return input.currentHaltDurationSec > 0L;
        }
        return input.currentHaltDurationSec > 0L;
    }

    @NonNull
    private static Result stopWithout(@NonNull Reason reason) {
        return new Result(Mode.STOP_WITHOUT_ALIGHTING, -1, reason);
    }
}
