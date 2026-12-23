package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Pure-Java time-aware live trip motion, dwell, halt, congestion-estimate and arrival analyzer.
 *
 * <p>Key separation rules:</p>
 * <ul>
 *   <li>Stationary/slow GPS alone never creates confirmed traffic delay. Traffic totals and
 *       {@link HaltReason#TRAFFIC_BLOCK} require {@link TrafficEvidence#isTrustworthy()}.</li>
 *   <li>Brief stationary pauses are ignored; prolonged halts become
 *       {@link TripState#UNEXPECTED_HALT} unless trustworthy traffic evidence exists.</li>
 *   <li>Standing at a mapped stop is boarding/drop-off dwell up to the expected dwell plus
 *       grace; excess time is not silently relabelled as traffic.</li>
 *   <li>Short low-speed periods near a stop are approach, not congestion. Sustained slow
 *       movement outside approach is a congestion estimate only.</li>
 *   <li>Reaching the destination geofence does not complete the trip by itself; after sustained
 *       stationary evidence the analyzer enters {@link TripState#ARRIVAL_PENDING} and waits for a
 *       real vehicle-exit transition or explicit user confirmation.</li>
 * </ul>
 */
public final class TrafficAndHaltAnalyzer {

    public static final double DEFAULT_STOP_RADIUS_METERS = 80.0;
    public static final long DEFAULT_STATIONARY_WARNING_SEC = 180L;
    public static final long DWELL_GRACE_BUFFER_SEC = 15L;
    public static final long SHORT_PAUSE_SEC = 8L;
    public static final long SLOW_CONGESTION_CONFIRM_SEC = 15L;
    public static final long ARRIVAL_DWELL_CONFIRM_SEC = 30L;
    public static final double STATIONARY_SPEED_THRESHOLD_KMH = 3.0;
    public static final double CREEPING_MAX_SPEED_KMH = 12.0;

    private final double stopRadiusMeters;
    private final long stationaryWarningSec;

    private TripState currentState = TripState.WAITING;
    private TripState lastMovingState = TripState.MOVING;
    private HaltReason activeHaltReason = HaltReason.NONE;

    private long totalMovingSec = 0L;
    private long totalStopDwellSec = 0L;
    private long totalTrafficDelaySec = 0L;
    private long totalUnexpectedHaltSec = 0L;
    private long totalSlowCongestionSec = 0L;

    private long currentHaltDurationSec = 0L;
    private long currentStopDwellSec = 0L;
    private long destinationStationarySec = 0L;
    private long slowMovingSec = 0L;
    private boolean stationaryWarningActive = false;
    private boolean arrivalPending = false;
    private boolean destinationContext = false;

    public TrafficAndHaltAnalyzer() {
        this(DEFAULT_STOP_RADIUS_METERS, DEFAULT_STATIONARY_WARNING_SEC);
    }

    public TrafficAndHaltAnalyzer(double stopRadiusMeters, long stationaryWarningSec) {
        this.stopRadiusMeters = stopRadiusMeters > 0
                ? stopRadiusMeters : DEFAULT_STOP_RADIUS_METERS;
        this.stationaryWarningSec = stationaryWarningSec > 0
                ? stationaryWarningSec : DEFAULT_STATIONARY_WARNING_SEC;
    }

    /**
     * Complete context for one accepted telemetry interval.
     */
    public static final class TickContext {
        public final long deltaSec;
        public final double speedKmh;
        public final double distToNearestStopM;
        public final int expectedStopDwellSec;
        public final boolean isDestinationStop;
        public final boolean insideStop;
        public final boolean approachingStop;
        public final boolean vehicleExitConfirmed;
        @NonNull
        public final TrafficEvidence trafficEvidence;

        public TickContext(
                long deltaSec,
                double speedKmh,
                double distToNearestStopM,
                int expectedStopDwellSec,
                boolean isDestinationStop,
                boolean insideStop,
                boolean approachingStop,
                boolean vehicleExitConfirmed,
                @Nullable TrafficEvidence trafficEvidence) {
            this.deltaSec = Math.max(0L, deltaSec);
            this.speedKmh = Math.max(0.0, speedKmh);
            this.distToNearestStopM = distToNearestStopM;
            this.expectedStopDwellSec = expectedStopDwellSec;
            this.isDestinationStop = isDestinationStop;
            this.insideStop = insideStop;
            this.approachingStop = approachingStop;
            this.vehicleExitConfirmed = vehicleExitConfirmed;
            this.trafficEvidence = trafficEvidence != null
                    ? trafficEvidence : TrafficEvidence.NONE;
        }
    }

    /**
     * Snapshot returned after each telemetry tick.
     */
    public static final class AnalysisSnapshot {
        public final TripState state;
        public final long totalMovingSec;
        public final long totalStopDwellSec;
        public final long totalTrafficDelaySec;
        public final long totalUnexpectedHaltSec;
        public final long totalSlowCongestionSec;
        public final long currentHaltDurationSec;
        public final boolean stationaryWarningActive;
        public final HaltReason activeHaltReason;
        public final boolean arrivalPending;
        public final boolean nearDestination;

        public AnalysisSnapshot(
                TripState state,
                long totalMovingSec,
                long totalStopDwellSec,
                long totalTrafficDelaySec,
                long totalUnexpectedHaltSec,
                long totalSlowCongestionSec,
                long currentHaltDurationSec,
                boolean stationaryWarningActive,
                HaltReason activeHaltReason,
                boolean arrivalPending,
                boolean nearDestination) {
            this.state = state;
            this.totalMovingSec = totalMovingSec;
            this.totalStopDwellSec = totalStopDwellSec;
            this.totalTrafficDelaySec = totalTrafficDelaySec;
            this.totalUnexpectedHaltSec = totalUnexpectedHaltSec;
            this.totalSlowCongestionSec = totalSlowCongestionSec;
            this.currentHaltDurationSec = currentHaltDurationSec;
            this.stationaryWarningActive = stationaryWarningActive;
            this.activeHaltReason = activeHaltReason;
            this.arrivalPending = arrivalPending;
            this.nearDestination = nearDestination;
        }

        public long activeElapsedSec() {
            return totalMovingSec + totalStopDwellSec
                    + totalTrafficDelaySec + totalUnexpectedHaltSec;
        }

        public long getTotalUnexpectedHaltSec() {
            return totalUnexpectedHaltSec;
        }

        public long getTotalSlowCongestionSec() {
            return totalSlowCongestionSec;
        }
    }

    /**
     * Convenience overload kept for callers/tests using the original six-argument form.
     * It never supplies trustworthy traffic evidence, so stationary readings are never
     * classified as confirmed traffic.
     */
    public AnalysisSnapshot onTick(
            long deltaSec,
            double speedKmh,
            double distToNearestStopM,
            int expectedStopDwellSec,
            boolean isDestinationStop,
            boolean inVehicleExited) {
        boolean inside = distToNearestStopM <= stopRadiusMeters;
        boolean approaching = distToNearestStopM <= Math.max(stopRadiusMeters * 2.5, 150.0);
        return tick(new TickContext(
                deltaSec,
                speedKmh,
                distToNearestStopM,
                expectedStopDwellSec,
                isDestinationStop,
                inside,
                approaching,
                inVehicleExited,
                TrafficEvidence.NONE));
    }

    public AnalysisSnapshot tick(@NonNull TickContext context) {
        if (currentState == TripState.ARRIVED) {
            return snapshot();
        }
        long deltaSec = context.deltaSec;
        if (deltaSec <= 0L) {
            return snapshot();
        }

        boolean hasTrafficEvidence = context.trafficEvidence.isTrustworthy();
        boolean stationary = context.speedKmh < STATIONARY_SPEED_THRESHOLD_KMH;

        // Destination handling: geofence + sustained stationary evidence + explicit exit/confirm.
        if (context.isDestinationStop && context.insideStop) {
            destinationContext = true;
            if (stationary) {
                destinationStationarySec += deltaSec;
                currentHaltDurationSec += deltaSec;
                currentStopDwellSec += deltaSec;
                totalStopDwellSec += deltaSec;
                stationaryWarningActive = false;
                if (destinationStationarySec >= ARRIVAL_DWELL_CONFIRM_SEC) {
                    arrivalPending = true;
                    if (context.vehicleExitConfirmed) {
                        currentState = TripState.ARRIVED;
                        arrivalPending = false;
                        activeHaltReason = HaltReason.NONE;
                        return snapshot();
                    }
                    currentState = TripState.ARRIVAL_PENDING;
                } else {
                    arrivalPending = false;
                    currentState = TripState.APPROACHING_STOP;
                    lastMovingState = TripState.APPROACHING_STOP;
                }
            } else {
                destinationStationarySec = 0L;
                currentHaltDurationSec = 0L;
                currentStopDwellSec = 0L;
                arrivalPending = false;
                stationaryWarningActive = false;
                currentState = TripState.APPROACHING_STOP;
                lastMovingState = TripState.APPROACHING_STOP;
                slowMovingSec = 0L;
                totalMovingSec += deltaSec;
            }
            activeHaltReason = HaltReason.NONE;
            return snapshot();
        }

        if (destinationContext || arrivalPending) {
            destinationContext = false;
            destinationStationarySec = 0L;
            currentHaltDurationSec = 0L;
            currentStopDwellSec = 0L;
            arrivalPending = false;
        }

        if (stationary) {
            currentHaltDurationSec += deltaSec;
            if (context.insideStop && context.expectedStopDwellSec > 0) {
                long allowedDwell = context.expectedStopDwellSec + DWELL_GRACE_BUFFER_SEC;
                long prevDwell = currentStopDwellSec;
                long nextDwell = prevDwell + deltaSec;
                if (nextDwell <= allowedDwell) {
                    totalStopDwellSec += deltaSec;
                    currentStopDwellSec = nextDwell;
                    currentState = TripState.BOARDING_DWELL;
                    activeHaltReason = HaltReason.BOARDING_DWELL;
                    stationaryWarningActive = false;
                } else {
                    long dwellPortion = Math.max(0L, allowedDwell - prevDwell);
                    long excess = deltaSec - dwellPortion;
                    totalStopDwellSec += dwellPortion;
                    currentStopDwellSec = allowedDwell;
                    classifyExcessStationary(excess, hasTrafficEvidence);
                    stationaryWarningActive = currentState == TripState.TRAFFIC_BLOCK
                            || currentState == TripState.UNEXPECTED_HALT
                            ? currentHaltDurationSec >= stationaryWarningSec
                            : false;
                }
            } else if (hasTrafficEvidence) {
                totalTrafficDelaySec += deltaSec;
                currentState = TripState.TRAFFIC_BLOCK;
                activeHaltReason = HaltReason.TRAFFIC_BLOCK;
                stationaryWarningActive = currentHaltDurationSec >= stationaryWarningSec;
            } else {
                // Brief pauses (up to SHORT_PAUSE_SEC) are ignored. Once a pause becomes a
                // prolonged halt, only the time beyond the brief-pause threshold counts as an
                // unexpected halt; the threshold portion is never retroactively billed.
                long haltBeforeTick = currentHaltDurationSec - deltaSec;
                long creditedThrough = Math.max(haltBeforeTick, SHORT_PAUSE_SEC);
                long excess = Math.max(0L, currentHaltDurationSec - creditedThrough);
                if (excess <= 0L) {
                    currentState = lastMovingState == TripState.WAITING
                            ? TripState.MOVING : lastMovingState;
                    activeHaltReason = HaltReason.NONE;
                    stationaryWarningActive = false;
                } else {
                    totalUnexpectedHaltSec += excess;
                    currentState = TripState.UNEXPECTED_HALT;
                    activeHaltReason = HaltReason.UNEXPECTED_HALT;
                    stationaryWarningActive = currentHaltDurationSec >= stationaryWarningSec;
                }
            }
            return snapshot();
        }

        // Moving.
        currentHaltDurationSec = 0L;
        currentStopDwellSec = 0L;
        stationaryWarningActive = false;
        activeHaltReason = HaltReason.NONE;
        totalMovingSec += deltaSec;

        if (context.speedKmh < CREEPING_MAX_SPEED_KMH) {
            if (context.approachingStop) {
                slowMovingSec = 0L;
                currentState = TripState.APPROACHING_STOP;
                lastMovingState = TripState.APPROACHING_STOP;
            } else {
                slowMovingSec += deltaSec;
                if (slowMovingSec >= SLOW_CONGESTION_CONFIRM_SEC) {
                    if (hasTrafficEvidence) {
                        totalTrafficDelaySec += deltaSec;
                        currentState = TripState.TRAFFIC_BLOCK;
                        activeHaltReason = HaltReason.TRAFFIC_BLOCK;
                    } else {
                        totalSlowCongestionSec += deltaSec;
                        currentState = TripState.CREEPING_CONGESTION;
                    }
                    lastMovingState = currentState;
                } else {
                    currentState = TripState.MOVING;
                    lastMovingState = TripState.MOVING;
                }
            }
        } else {
            slowMovingSec = 0L;
            currentState = context.approachingStop
                    ? TripState.APPROACHING_STOP : TripState.MOVING;
            lastMovingState = currentState;
        }
        return snapshot();
    }

    private void classifyExcessStationary(long excessSec, boolean hasTrafficEvidence) {
        if (excessSec <= 0L) {
            return;
        }
        if (hasTrafficEvidence) {
            totalTrafficDelaySec += excessSec;
            currentState = TripState.TRAFFIC_BLOCK;
            activeHaltReason = HaltReason.TRAFFIC_BLOCK;
        } else {
            totalUnexpectedHaltSec += excessSec;
            currentState = TripState.UNEXPECTED_HALT;
            activeHaltReason = HaltReason.UNEXPECTED_HALT;
        }
    }

    /**
     * Explicit user confirmation fallback used when no vehicle-exit/activity transition is
     * available. Only completes an arrival that has already reached ARRIVAL_PENDING after the
     * sustained stationary confirmation period.
     */
    public AnalysisSnapshot confirmArrivalByUser() {
        if (currentState != TripState.ARRIVED && arrivalPending) {
            currentState = TripState.ARRIVED;
            arrivalPending = false;
            stationaryWarningActive = false;
            activeHaltReason = HaltReason.NONE;
        }
        return snapshot();
    }

    /**
     * Real vehicle-exit/activity transition signal, when implemented and permission-granted.
     * Like user confirmation, it can complete only a sustained ARRIVAL_PENDING arrival.
     */
    public AnalysisSnapshot confirmVehicleExit() {
        if (currentState != TripState.ARRIVED && arrivalPending) {
            currentState = TripState.ARRIVED;
            arrivalPending = false;
            stationaryWarningActive = false;
            activeHaltReason = HaltReason.NONE;
        }
        return snapshot();
    }

    public static final class RestoreState {
        @NonNull
        public final TripState currentState;
        @NonNull
        public final TripState lastMovingState;
        @NonNull
        public final HaltReason activeHaltReason;
        public final long totalMovingSec;
        public final long totalStopDwellSec;
        public final long totalTrafficDelaySec;
        public final long totalUnexpectedHaltSec;
        public final long totalSlowCongestionSec;
        public final long currentHaltDurationSec;
        public final long currentStopDwellSec;
        public final long destinationStationarySec;
        public final long slowMovingSec;
        public final boolean stationaryWarningActive;
        public final boolean arrivalPending;
        public final boolean destinationContext;

        public RestoreState(
                @NonNull TripState currentState,
                @NonNull TripState lastMovingState,
                @Nullable HaltReason activeHaltReason,
                long totalMovingSec,
                long totalStopDwellSec,
                long totalTrafficDelaySec,
                long totalUnexpectedHaltSec,
                long totalSlowCongestionSec,
                long currentHaltDurationSec,
                long currentStopDwellSec,
                long destinationStationarySec,
                long slowMovingSec,
                boolean stationaryWarningActive,
                boolean arrivalPending,
                boolean destinationContext) {
            this.currentState = currentState;
            this.lastMovingState = lastMovingState;
            this.activeHaltReason = activeHaltReason != null
                    ? activeHaltReason : HaltReason.NONE;
            this.totalMovingSec = totalMovingSec;
            this.totalStopDwellSec = totalStopDwellSec;
            this.totalTrafficDelaySec = totalTrafficDelaySec;
            this.totalUnexpectedHaltSec = totalUnexpectedHaltSec;
            this.totalSlowCongestionSec = totalSlowCongestionSec;
            this.currentHaltDurationSec = currentHaltDurationSec;
            this.currentStopDwellSec = currentStopDwellSec;
            this.destinationStationarySec = destinationStationarySec;
            this.slowMovingSec = slowMovingSec;
            this.stationaryWarningActive = stationaryWarningActive;
            this.arrivalPending = arrivalPending;
            this.destinationContext = destinationContext;
        }
    }

    /**
     * Validates and restores previously persisted counters/stop state after a process death.
     * Restoring never advances timers or invents elapsed time; the caller must start the next
     * accepted fix from a fresh elapsed-time anchor.
     *
     * @return true when state was valid and restored; false leaves this analyzer unchanged
     */
    public boolean restore(@Nullable RestoreState state) {
        if (state == null) {
            return false;
        }
        if (state.currentState == TripState.ARRIVED) {
            return false;
        }
        if (state.totalMovingSec < 0L
                || state.totalStopDwellSec < 0L
                || state.totalTrafficDelaySec < 0L
                || state.totalUnexpectedHaltSec < 0L
                || state.totalSlowCongestionSec < 0L
                || state.currentHaltDurationSec < 0L
                || state.currentStopDwellSec < 0L
                || state.destinationStationarySec < 0L
                || state.slowMovingSec < 0L) {
            return false;
        }
        if (state.currentStopDwellSec > state.totalStopDwellSec
                || state.destinationStationarySec > state.totalStopDwellSec
                || state.slowMovingSec > state.totalMovingSec) {
            return false;
        }
        long activeElapsed = state.totalMovingSec + state.totalStopDwellSec
                + state.totalTrafficDelaySec + state.totalUnexpectedHaltSec;
        if (state.currentHaltDurationSec > activeElapsed + SHORT_PAUSE_SEC) {
            return false;
        }
        boolean pending = state.currentState == TripState.ARRIVAL_PENDING;
        if (state.arrivalPending != pending) {
            return false;
        }
        TripState restoredMovingState = state.lastMovingState;
        if (restoredMovingState == TripState.WAITING
                || restoredMovingState == TripState.ARRIVED
                || restoredMovingState == TripState.ARRIVAL_PENDING) {
            restoredMovingState = TripState.MOVING;
        }
        HaltReason restoredReason;
        switch (state.currentState) {
            case BOARDING_DWELL:
                restoredReason = HaltReason.BOARDING_DWELL;
                break;
            case TRAFFIC_BLOCK:
                restoredReason = HaltReason.TRAFFIC_BLOCK;
                break;
            case UNEXPECTED_HALT:
                restoredReason = HaltReason.UNEXPECTED_HALT;
                break;
            default:
                restoredReason = HaltReason.NONE;
                break;
        }
        currentState = state.currentState;
        lastMovingState = restoredMovingState;
        activeHaltReason = restoredReason;
        totalMovingSec = state.totalMovingSec;
        totalStopDwellSec = state.totalStopDwellSec;
        totalTrafficDelaySec = state.totalTrafficDelaySec;
        totalUnexpectedHaltSec = state.totalUnexpectedHaltSec;
        totalSlowCongestionSec = state.totalSlowCongestionSec;
        currentHaltDurationSec = state.currentHaltDurationSec;
        currentStopDwellSec = state.currentStopDwellSec;
        destinationStationarySec = state.destinationStationarySec;
        slowMovingSec = state.slowMovingSec;
        arrivalPending = pending;
        destinationContext = state.destinationContext || pending;
        stationaryWarningActive = state.stationaryWarningActive
                && currentHaltDurationSec >= stationaryWarningSec
                && (currentState == TripState.UNEXPECTED_HALT
                || currentState == TripState.TRAFFIC_BLOCK);
        return true;
    }

    @NonNull
    public RestoreState exportState() {
        return new RestoreState(
                currentState,
                lastMovingState,
                activeHaltReason,
                totalMovingSec,
                totalStopDwellSec,
                totalTrafficDelaySec,
                totalUnexpectedHaltSec,
                totalSlowCongestionSec,
                currentHaltDurationSec,
                currentStopDwellSec,
                destinationStationarySec,
                slowMovingSec,
                stationaryWarningActive,
                arrivalPending,
                destinationContext);
    }

    public AnalysisSnapshot snapshot() {
        return new AnalysisSnapshot(
                currentState,
                totalMovingSec,
                totalStopDwellSec,
                totalTrafficDelaySec,
                totalUnexpectedHaltSec,
                totalSlowCongestionSec,
                currentHaltDurationSec,
                stationaryWarningActive,
                activeHaltReason,
                arrivalPending,
                destinationContext);
    }

    public TripState getCurrentState() {
        return currentState;
    }

    public long getTotalMovingSec() {
        return totalMovingSec;
    }

    public long getTotalStopDwellSec() {
        return totalStopDwellSec;
    }

    public long getTotalTrafficDelaySec() {
        return totalTrafficDelaySec;
    }

    public long getTotalUnexpectedHaltSec() {
        return totalUnexpectedHaltSec;
    }

    public long getTotalSlowCongestionSec() {
        return totalSlowCongestionSec;
    }

    public boolean isStationaryWarningActive() {
        return stationaryWarningActive;
    }

    public boolean isArrivalPending() {
        return arrivalPending;
    }

    public double getStopRadiusMeters() {
        return stopRadiusMeters;
    }
}
