package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Deterministic pure-Java GPS simulation engine for explicitly started developer test trips.
 *
 * <p>The engine follows the decoded saved-route polyline with realistic acceleration, a
 * service-class-scaled cruise cap, braking before eligible mapped stops, dwell at those stops,
 * a terminal dwell at the destination, and automatic completion once the terminal dwell ends.
 * Only GPS match-target stops (valid mapped or approximate coordinates; never unresolved or
 * conflicting pins) can produce simulated stop arrivals; remaining stops stay in the ordered
 * route but never become simulated geofence stops.</p>
 *
 * <p>This class performs no Android location requests and produces only pure kinematic state.
 * {@code LiveTrackingService} converts each tick into a coherent {@code Location} fix and feeds
 * it through the same location-processing pipeline used for real GPS fixes.</p>
 */
public final class GpsSimulationEngine {

    public static final double ACCELERATION_MPS2 = 1.0;
    public static final double DECELERATION_MPS2 = 1.2;
    public static final double BASE_CRUISE_SPEED_KMH = 60.0;
    public static final double MIN_CRUISE_SPEED_KMH = 30.0;
    public static final double MAX_CRUISE_SPEED_KMH = 60.0;

    /**
     * Terminal linger is long enough for the real destination dwell analyzer to reach
     * ARRIVAL_PENDING before the simulator-only exit confirmation runs.
     */
    public static final long MIN_TERMINAL_DWELL_SEC =
            TrafficAndHaltAnalyzer.ARRIVAL_DWELL_CONFIRM_SEC + 2L;

    private static final double ARRIVAL_EPSILON_METERS = 0.05;

    public enum Phase {
        STOPPED,
        ACCELERATING,
        CRUISING,
        DECELERATING,
        STOP_DWELL,
        TERMINAL_DWELL,
        COMPLETED
    }

    /**
     * Ordered stop descriptor supplied by the caller. {@code stopIndex} is the route stop order
     * index; {@code hasCoordinates} mirrors {@code StopEntity.hasCoordinates}.
     */
    public static final class StopSpec {
        public final int stopIndex;
        public final boolean hasCoordinates;
        public final double latitude;
        public final double longitude;
        @Nullable
        public final StopType stopType;
        public final boolean isFareStage;
        public final int defaultDwellSec;
        @Nullable
        public final String coordinateStatus;

        public StopSpec(
                int stopIndex,
                boolean hasCoordinates,
                double latitude,
                double longitude,
                @Nullable StopType stopType,
                boolean isFareStage,
                int defaultDwellSec) {
            this(stopIndex, hasCoordinates, latitude, longitude, stopType,
                    isFareStage, defaultDwellSec, null);
        }

        public StopSpec(
                int stopIndex,
                boolean hasCoordinates,
                double latitude,
                double longitude,
                @Nullable StopType stopType,
                boolean isFareStage,
                int defaultDwellSec,
                @Nullable String coordinateStatus) {
            this.stopIndex = stopIndex;
            this.hasCoordinates = hasCoordinates;
            this.latitude = latitude;
            this.longitude = longitude;
            this.stopType = stopType;
            this.isFareStage = isFareStage;
            this.defaultDwellSec = defaultDwellSec;
            this.coordinateStatus = coordinateStatus;
        }

        public boolean isGpsMatchTarget() {
            return StopCoordinatePolicy.isGpsMatchTarget(
                    hasCoordinates, latitude, longitude, coordinateStatus);
        }
    }

    /**
     * One deterministic simulation step output.
     */
    public static final class TickResult {
        public final double distanceAlongRouteMeters;
        public final double latitude;
        public final double longitude;
        public final double bearingDegrees;
        public final double speedKmh;
        @NonNull
        public final Phase phase;
        public final boolean completed;
        @NonNull
        public final List<Integer> arrivedStopIndices;

        TickResult(
                double distanceAlongRouteMeters,
                double latitude,
                double longitude,
                double bearingDegrees,
                double speedKmh,
                @NonNull Phase phase,
                boolean completed,
                @Nullable List<Integer> arrivedStopIndices) {
            this.distanceAlongRouteMeters = distanceAlongRouteMeters;
            this.latitude = latitude;
            this.longitude = longitude;
            this.bearingDegrees = bearingDegrees;
            this.speedKmh = speedKmh;
            this.phase = phase;
            this.completed = completed;
            this.arrivedStopIndices = arrivedStopIndices != null
                    && !arrivedStopIndices.isEmpty()
                    ? Collections.unmodifiableList(new ArrayList<>(arrivedStopIndices))
                    : Collections.<Integer>emptyList();
        }
    }

    private static final class PlannedStop {
        final int stopIndex;
        final double alongMeters;
        final int dwellSec;
        final boolean terminal;
        final boolean emitArrivalEvent;

        PlannedStop(
                int stopIndex,
                double alongMeters,
                int dwellSec,
                boolean terminal,
                boolean emitArrivalEvent) {
            this.stopIndex = stopIndex;
            this.alongMeters = alongMeters;
            this.dwellSec = dwellSec;
            this.terminal = terminal;
            this.emitArrivalEvent = emitArrivalEvent;
        }
    }

    @NonNull
    private final GpsSimulationPath path;
    @NonNull
    private final ServiceClassProfile profile;
    @NonNull
    private final List<PlannedStop> plannedStops;
    private final boolean valid;
    private final double cruiseSpeedMps;

    private double distanceMeters = 0.0;
    private double speedMps = 0.0;
    @NonNull
    private Phase phase = Phase.STOPPED;
    private int nextStopCursor = 0;
    private boolean dwelling = false;
    private int dwellStopCursor = -1;
    private double dwellRemainingSec = 0.0;
    private boolean completed = false;

    public GpsSimulationEngine(
            @Nullable List<LatLngPoint> polyline,
            @Nullable List<StopSpec> stops,
            @Nullable ServiceClass serviceClass) {
        this.path = new GpsSimulationPath(polyline != null
                ? polyline : Collections.<LatLngPoint>emptyList());
        ServiceClass resolvedClass = serviceClass != null ? serviceClass : ServiceClass.ORD;
        this.profile = ServiceClassProfile.of(resolvedClass);
        this.cruiseSpeedMps = computeCruiseSpeedKmh(this.profile) / 3.6;
        this.valid = path.isValid();
        this.plannedStops = valid
                ? buildPlannedStops(stops)
                : Collections.<PlannedStop>emptyList();
    }

    public static double computeCruiseSpeedKmh(@NonNull ServiceClassProfile profile) {
        double scaled = BASE_CRUISE_SPEED_KMH * profile.getCruiseFactor();
        return Math.max(MIN_CRUISE_SPEED_KMH, Math.min(MAX_CRUISE_SPEED_KMH, scaled));
    }

    public boolean isValid() {
        return valid;
    }

    public double getTotalLengthMeters() {
        return path.getTotalLengthMeters();
    }

    public double getCruiseSpeedKmh() {
        return cruiseSpeedMps * 3.6;
    }

    public double getDistanceAlongRouteMeters() {
        return distanceMeters;
    }

    public double getCurrentSpeedKmh() {
        return speedMps * 3.6;
    }

    @NonNull
    public Phase getPhase() {
        return phase;
    }

    public boolean isCompleted() {
        return completed;
    }

    public int getPlannedStopCount() {
        return plannedStops.size();
    }

    /**
     * Current simulated state without advancing the clock (used for the initial origin fix).
     */
    @NonNull
    public TickResult currentResult() {
        return buildResult(phase, completed, null);
    }

    /**
     * Advances the deterministic kinematics by {@code deltaSeconds}. Usually one second per
     * simulated GPS tick. Non-positive deltas and calls after completion do not move or emit
     * duplicate stop events.
     */
    @NonNull
    public TickResult advance(double deltaSeconds) {
        if (!valid) {
            return currentResult();
        }
        if (deltaSeconds <= 0.0 || completed) {
            return currentResult();
        }
        double dt = deltaSeconds;

        if (dwelling) {
            dwellRemainingSec -= dt;
            if (dwellRemainingSec > 0.0) {
                return buildResult(phase, false, null);
            }
            dwellRemainingSec = 0.0;
            PlannedStop stop = plannedStops.get(dwellStopCursor);
            dwelling = false;
            dwellStopCursor = -1;
            if (stop.terminal) {
                completed = true;
                speedMps = 0.0;
                phase = Phase.COMPLETED;
                return buildResult(phase, true, null);
            }
            speedMps = 0.0;
            return buildResult(Phase.STOP_DWELL, false, null);
        }

        if (nextStopCursor >= plannedStops.size()) {
            completed = true;
            speedMps = 0.0;
            phase = Phase.COMPLETED;
            return buildResult(phase, true, null);
        }

        PlannedStop nextStop = plannedStops.get(nextStopCursor);
        double remainingToStop = nextStop.alongMeters - distanceMeters;
        if (remainingToStop <= ARRIVAL_EPSILON_METERS) {
            return arriveAtStop(nextStop, dt);
        }

        double safeSpeed = Math.sqrt(2.0 * DECELERATION_MPS2 * remainingToStop);
        double nextSpeed;
        if (speedMps >= safeSpeed) {
            nextSpeed = Math.max(safeSpeed, speedMps - DECELERATION_MPS2 * dt);
        } else {
            nextSpeed = Math.min(
                    cruiseSpeedMps,
                    Math.min(safeSpeed, speedMps + ACCELERATION_MPS2 * dt));
        }
        double travel = nextSpeed * dt;
        Phase nextPhase;
        if (nextSpeed < speedMps - 1e-6) {
            nextPhase = Phase.DECELERATING;
        } else if (Math.abs(nextSpeed - cruiseSpeedMps) <= 1e-6) {
            nextPhase = Phase.CRUISING;
        } else if (nextSpeed > speedMps + 1e-6 || phase == Phase.STOPPED) {
            nextPhase = Phase.ACCELERATING;
        } else {
            nextPhase = phase;
        }

        if (distanceMeters + travel >= nextStop.alongMeters - ARRIVAL_EPSILON_METERS) {
            return arriveAtStop(nextStop, dt);
        }

        distanceMeters += travel;
        speedMps = Math.max(0.0, nextSpeed);
        phase = nextPhase;
        return buildResult(phase, false, null);
    }

    @NonNull
    private TickResult arriveAtStop(@NonNull PlannedStop stop, double dt) {
        distanceMeters = stop.alongMeters;
        speedMps = 0.0;
        dwelling = true;
        dwellStopCursor = nextStopCursor;
        nextStopCursor++;
        dwellRemainingSec = Math.max(0.0, stop.dwellSec - dt);
        phase = stop.terminal ? Phase.TERMINAL_DWELL : Phase.STOP_DWELL;

        if (stop.terminal) {
            if (dwellRemainingSec <= 0.0) {
                dwelling = false;
                dwellStopCursor = -1;
                completed = true;
                phase = Phase.COMPLETED;
            }
        } else if (dwellRemainingSec <= 0.0) {
            dwelling = false;
            dwellStopCursor = -1;
        }

        List<Integer> arrived = null;
        if (stop.emitArrivalEvent) {
            arrived = Collections.singletonList(stop.stopIndex);
        }
        return buildResult(phase, completed, arrived);
    }

    @NonNull
    private List<PlannedStop> buildPlannedStops(@Nullable List<StopSpec> stops) {
        List<PlannedStop> plan = new ArrayList<>();
        double totalLength = path.getTotalLengthMeters();
        if (stops == null || stops.isEmpty()) {
            plan.add(new PlannedStop(
                    -1, totalLength, (int) MIN_TERMINAL_DWELL_SEC, true, false));
            return Collections.unmodifiableList(plan);
        }

        double lastAlong = 0.0;
        boolean terminalPlanned = false;
        for (int i = 0; i < stops.size(); i++) {
            StopSpec stop = stops.get(i);
            if (stop == null) {
                continue;
            }
            boolean mapped = stop.isGpsMatchTarget();
            boolean terminal = i == stops.size() - 1;
            if (!mapped) {
                continue;
            }
            if (i == 0 && !terminal) {
                // The origin is the starting point; it is verified on the first fix rather than
                // added as a mid-route dwell stop.
                continue;
            }
            boolean classStops = profile.stopsAt(stop.stopType, stop.isFareStage);
            if (!terminal && !classStops) {
                continue;
            }

            double projected = path.projectAlongRouteMeters(stop.latitude, stop.longitude);
            if (!Double.isFinite(projected)) {
                projected = lastAlong;
            }
            double along = Math.max(lastAlong, Math.max(0.0, Math.min(totalLength, projected)));
            int dwellSec;
            if (terminal) {
                int expected = profile.expectedDwellSec(
                        stop.stopType, stop.isFareStage, stop.defaultDwellSec);
                dwellSec = (int) Math.max(MIN_TERMINAL_DWELL_SEC, (long) expected);
            } else {
                dwellSec = profile.expectedDwellSec(
                        stop.stopType, stop.isFareStage, stop.defaultDwellSec);
                if (dwellSec <= 0) {
                    continue;
                }
            }
            plan.add(new PlannedStop(
                    stop.stopIndex, along, dwellSec, terminal, true));
            lastAlong = along;
            if (terminal) {
                terminalPlanned = true;
            }
        }

        if (!terminalPlanned) {
            int destinationIndex = stops.size() - 1;
            plan.add(new PlannedStop(
                    destinationIndex,
                    totalLength,
                    (int) MIN_TERMINAL_DWELL_SEC,
                    true,
                    false));
        }
        return Collections.unmodifiableList(plan);
    }

    @NonNull
    private TickResult buildResult(
            @NonNull Phase resultPhase,
            boolean resultCompleted,
            @Nullable List<Integer> arrivedStopIndices) {
        GpsSimulationPath.Position position = path.positionAt(distanceMeters);
        return new TickResult(
                distanceMeters,
                position.latitude,
                position.longitude,
                position.bearingDegrees,
                Math.max(0.0, speedMps * 3.6),
                resultPhase,
                resultCompleted,
                arrivedStopIndices);
    }
}
