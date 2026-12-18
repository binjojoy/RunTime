package com.titandev.runtime.domain;

/**
 * Pure-Java live trip motion, boarding dwell, traffic block, and 2-stage arrival analyzer.
 */
public final class TrafficAndHaltAnalyzer {

    public static final double DEFAULT_STOP_RADIUS_METERS = 80.0;
    public static final long DEFAULT_STATIONARY_WARNING_SEC = 180L;
    public static final long DWELL_GRACE_BUFFER_SEC = 15L;
    public static final long ARRIVAL_DWELL_CONFIRM_SEC = 15L;
    public static final double STATIONARY_SPEED_THRESHOLD_KMH = 3.0;
    public static final double CREEPING_MAX_SPEED_KMH = 12.0;

    private final double stopRadiusMeters;
    private final long stationaryWarningSec;

    private TripState currentState = TripState.MOVING;
    private long totalMovingSec = 0L;
    private long totalStopDwellSec = 0L;
    private long totalTrafficDelaySec = 0L;

    private long currentHaltDurationSec = 0L;
    private long currentStopDwellSec = 0L;
    private long destinationStationarySec = 0L;
    private boolean stationaryWarningActive = false;

    public TrafficAndHaltAnalyzer() {
        this(DEFAULT_STOP_RADIUS_METERS, DEFAULT_STATIONARY_WARNING_SEC);
    }

    public TrafficAndHaltAnalyzer(double stopRadiusMeters, long stationaryWarningSec) {
        this.stopRadiusMeters = stopRadiusMeters > 0 ? stopRadiusMeters : DEFAULT_STOP_RADIUS_METERS;
        this.stationaryWarningSec = stationaryWarningSec > 0 ? stationaryWarningSec : DEFAULT_STATIONARY_WARNING_SEC;
    }

    /**
     * Snapshot returned after each telemetry tick.
     */
    public static final class AnalysisSnapshot {
        public final TripState state;
        public final long totalMovingSec;
        public final long totalStopDwellSec;
        public final long totalTrafficDelaySec;
        public final long currentHaltDurationSec;
        public final boolean stationaryWarningActive;
        public final HaltReason activeHaltReason;

        public AnalysisSnapshot(
                TripState state,
                long totalMovingSec,
                long totalStopDwellSec,
                long totalTrafficDelaySec,
                long currentHaltDurationSec,
                boolean stationaryWarningActive,
                HaltReason activeHaltReason) {
            this.state = state;
            this.totalMovingSec = totalMovingSec;
            this.totalStopDwellSec = totalStopDwellSec;
            this.totalTrafficDelaySec = totalTrafficDelaySec;
            this.currentHaltDurationSec = currentHaltDurationSec;
            this.stationaryWarningActive = stationaryWarningActive;
            this.activeHaltReason = activeHaltReason;
        }
    }

    /**
     * Processes one telemetry interval ({@code deltaSec} seconds).
     *
     * @param deltaSec               elapsed seconds since previous sample
     * @param speedKmh               instantaneous speed in km/h
     * @param distToNearestStopM     distance to nearest stop in meters
     * @param expectedStopDwellSec   expected dwell at the nearest stop (0 if skipped)
     * @param isDestinationStop      true if nearest stop is the trip destination
     * @param inVehicleExited        true if ActivityRecognition reports user exited vehicle
     */
    public AnalysisSnapshot onTick(
            long deltaSec,
            double speedKmh,
            double distToNearestStopM,
            int expectedStopDwellSec,
            boolean isDestinationStop,
            boolean inVehicleExited) {
        if (currentState == TripState.ARRIVED) {
            return snapshot();
        }
        if (deltaSec <= 0) {
            return snapshot();
        }

        boolean insideStop = distToNearestStopM <= stopRadiusMeters;
        boolean stationary = speedKmh < STATIONARY_SPEED_THRESHOLD_KMH;

        // 2-stage destination arrival confirmation
        if (isDestinationStop && insideStop) {
            if (inVehicleExited) {
                currentState = TripState.ARRIVED;
                stationaryWarningActive = false;
                return snapshot();
            }
            if (stationary) {
                destinationStationarySec += deltaSec;
                totalStopDwellSec += deltaSec;
                currentHaltDurationSec += deltaSec;
                currentState = TripState.BOARDING_DWELL;
                if (destinationStationarySec >= ARRIVAL_DWELL_CONFIRM_SEC) {
                    currentState = TripState.ARRIVED;
                    stationaryWarningActive = false;
                }
                return snapshot();
            } else {
                destinationStationarySec = 0L;
            }
        } else {
            destinationStationarySec = 0L;
        }

        if (stationary) {
            currentHaltDurationSec += deltaSec;
            if (insideStop && expectedStopDwellSec > 0) {
                long allowedDwell = expectedStopDwellSec + DWELL_GRACE_BUFFER_SEC;
                long prevDwell = currentStopDwellSec;
                long nextDwell = prevDwell + deltaSec;

                if (nextDwell <= allowedDwell) {
                    totalStopDwellSec += deltaSec;
                    currentStopDwellSec = nextDwell;
                    currentState = TripState.BOARDING_DWELL;
                } else if (prevDwell < allowedDwell) {
                    long dwellPortion = allowedDwell - prevDwell;
                    long trafficPortion = deltaSec - dwellPortion;
                    totalStopDwellSec += dwellPortion;
                    totalTrafficDelaySec += trafficPortion;
                    currentStopDwellSec = allowedDwell;
                    currentState = TripState.TRAFFIC_BLOCK;
                } else {
                    totalTrafficDelaySec += deltaSec;
                    currentState = TripState.TRAFFIC_BLOCK;
                }
            } else {
                totalTrafficDelaySec += deltaSec;
                currentState = TripState.TRAFFIC_BLOCK;
            }

            if (currentHaltDurationSec >= stationaryWarningSec) {
                stationaryWarningActive = true;
            }
        } else {
            currentHaltDurationSec = 0L;
            currentStopDwellSec = 0L;
            stationaryWarningActive = false;
            totalMovingSec += deltaSec;
            if (speedKmh < CREEPING_MAX_SPEED_KMH) {
                currentState = TripState.CREEPING_CONGESTION;
            } else {
                currentState = TripState.MOVING;
            }
        }

        return snapshot();
    }

    public AnalysisSnapshot snapshot() {
        HaltReason reason = HaltReason.NONE;
        if (currentState == TripState.BOARDING_DWELL) {
            reason = HaltReason.BOARDING_DWELL;
        } else if (currentState == TripState.TRAFFIC_BLOCK) {
            reason = HaltReason.TRAFFIC_BLOCK;
        }
        return new AnalysisSnapshot(
                currentState,
                totalMovingSec,
                totalStopDwellSec,
                totalTrafficDelaySec,
                currentHaltDurationSec,
                stationaryWarningActive,
                reason);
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

    public boolean isStationaryWarningActive() {
        return stationaryWarningActive;
    }
}
