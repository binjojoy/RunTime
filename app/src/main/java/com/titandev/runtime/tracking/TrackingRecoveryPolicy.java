package com.titandev.runtime.tracking;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.domain.JourneyOutcome;
import com.titandev.runtime.domain.JourneyStatus;

/**
 * Pure-Java recovery decision rules shared by the recovery UI and tracking service.
 */
public final class TrackingRecoveryPolicy {

    private TrackingRecoveryPolicy() {
    }

    public enum RestoreMode {
        /** Snapshot is compatible and may restore its validated counters/state. */
        FULL_RESTORE,
        /** No trustworthy snapshot; restore an explicit waiting-for-location state only. */
        SAFE_WAITING,
        /** Trip, route or stop data is missing/terminal; resume must be refused safely. */
        INVALID
    }

    @NonNull
    public static RestoreMode determineRestoreMode(
            @Nullable TrackingRecoveryStore.RecoveryState snapshot,
            @Nullable TripEntity trip,
            @Nullable String loadedRouteId,
            boolean routeStopsValid,
            boolean geometryValid) {
        if (trip == null || trip.tripId <= 0L
                || isBlank(trip.routeId)
                || trip.getEffectiveStatus() == JourneyStatus.COMPLETED
                || trip.getEffectiveStatus() == JourneyStatus.CANCELLED) {
            return RestoreMode.INVALID;
        }
        if (isBlank(loadedRouteId)
                || !trip.routeId.equals(loadedRouteId)
                || !routeStopsValid
                || !geometryValid) {
            return RestoreMode.INVALID;
        }
        if (snapshot == null) {
            return RestoreMode.SAFE_WAITING;
        }
        if (snapshot.tripId != trip.tripId
                || snapshot.getEffectiveStatus() == JourneyStatus.COMPLETED
                || snapshot.getEffectiveStatus() == JourneyStatus.CANCELLED) {
            // Never apply a snapshot from another/unknown trip or a terminal snapshot.
            return RestoreMode.INVALID;
        }
        if (snapshot.routeId != null
                && !snapshot.routeId.trim().isEmpty()
                && !snapshot.routeId.trim().equals(trip.routeId)) {
            // Never apply a snapshot from another route to this trip.
            return RestoreMode.INVALID;
        }
        if (snapshot.requestedAtMillis > 0L
                && trip.requestedAtMillis > 0L
                && snapshot.requestedAtMillis != trip.requestedAtMillis) {
            return RestoreMode.INVALID;
        }
        if (snapshot.serviceClass != null
                && !snapshot.serviceClass.trim().isEmpty()
                && trip.serviceClass != null) {
            try {
                if (com.titandev.runtime.domain.ServiceClass.valueOf(
                        snapshot.serviceClass.trim()) != trip.serviceClass) {
                    return RestoreMode.INVALID;
                }
            } catch (IllegalArgumentException ignored) {
                return RestoreMode.SAFE_WAITING;
            }
        }
        if (snapshot.operator != null && !snapshot.operator.trim().isEmpty()) {
            try {
                if (com.titandev.runtime.domain.Operator.valueOf(
                        snapshot.operator.trim()) != trip.operator) {
                    return RestoreMode.INVALID;
                }
            } catch (IllegalArgumentException ignored) {
                return RestoreMode.SAFE_WAITING;
            }
        }
        if (!isValidStatusName(snapshot.journeyStatus)
                || (snapshot.liveJourneyStatus != null
                && !snapshot.liveJourneyStatus.trim().isEmpty()
                && !isValidStatusName(snapshot.liveJourneyStatus))) {
            // Corrupt lifecycle metadata cannot safely restore counters; resume in explicit
            // safe waiting state instead of guessing a prior active state.
            return RestoreMode.SAFE_WAITING;
        }
        return RestoreMode.FULL_RESTORE;
    }

    private static boolean isValidStatusName(@Nullable String value) {
        if (value == null || value.trim().isEmpty()) {
            return false;
        }
        try {
            JourneyStatus.valueOf(value.trim());
            return true;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    @NonNull
    public static JourneyStatus resolveRestoreStatus(
            @Nullable TrackingRecoveryStore.RecoveryState snapshot,
            @Nullable TripEntity trip) {
        JourneyStatus live = parseLiveStatus(snapshot);
        if (live != null && live.isRecoverable()) {
            if (live == JourneyStatus.PENDING_LOCATION_VERIFICATION) {
                return deriveWaitingStatus(snapshot, trip);
            }
            return live;
        }
        if (snapshot != null && snapshot.paused) {
            return JourneyStatus.PAUSED;
        }
        if (trip != null && trip.getEffectiveStatus().isRecoverable()
                && trip.getEffectiveStatus() != JourneyStatus.PENDING_LOCATION_VERIFICATION) {
            return trip.getEffectiveStatus();
        }
        if (snapshot != null) {
            String tripState = snapshot.tripState;
            if ("MOVING".equals(tripState)
                    || "APPROACHING_STOP".equals(tripState)
                    || "BOARDING_DWELL".equals(tripState)
                    || "CREEPING_CONGESTION".equals(tripState)
                    || "UNEXPECTED_HALT".equals(tripState)
                    || "TRAFFIC_BLOCK".equals(tripState)
                    || "ARRIVAL_PENDING".equals(tripState)) {
                return snapshot.paused ? JourneyStatus.PAUSED : JourneyStatus.ACTIVE;
            }
        }
        return deriveWaitingStatus(snapshot, trip);
    }

    @Nullable
    private static JourneyStatus parseLiveStatus(
            @Nullable TrackingRecoveryStore.RecoveryState snapshot) {
        if (snapshot == null) {
            return null;
        }
        if (snapshot.liveJourneyStatus != null && !snapshot.liveJourneyStatus.trim().isEmpty()) {
            try {
                JourneyStatus parsed = JourneyStatus.valueOf(snapshot.liveJourneyStatus.trim());
                if (parsed.isRecoverable()) {
                    return parsed;
                }
            } catch (IllegalArgumentException ignored) {
                // Fall back to the regular status below.
            }
        }
        if (snapshot.journeyStatus != null && !snapshot.journeyStatus.trim().isEmpty()) {
            try {
                JourneyStatus parsed = JourneyStatus.valueOf(snapshot.journeyStatus.trim());
                if (parsed.isRecoverable()) {
                    return parsed;
                }
            } catch (IllegalArgumentException ignored) {
                // Treat malformed status as interrupted and derive a safe waiting state.
            }
        }
        return null;
    }

    @NonNull
    public static JourneyStatus deriveWaitingStatus(
            @Nullable TrackingRecoveryStore.RecoveryState snapshot,
            @Nullable TripEntity trip) {
        if (trip != null) {
            if (trip.getEffectiveStatus() == JourneyStatus.WAITING_AT_ORIGIN
                    || trip.getEffectiveStatus() == JourneyStatus.WAITING_FOR_DEPARTURE) {
                return trip.getEffectiveStatus();
            }
            if (trip.observedOriginDepartureMillis != null
                    || trip.inferredOriginDepartureMillis != null
                    || trip.actualBoardingMillis != null) {
                return JourneyStatus.WAITING_FOR_DEPARTURE;
            }
            if (trip.boardingStopId != null
                    && trip.routeOriginStopId != null
                    && !trip.boardingStopId.equals(trip.routeOriginStopId)) {
                return JourneyStatus.WAITING_FOR_DEPARTURE;
            }
        }
        if (snapshot != null
                && (Math.abs(snapshot.progressFraction) > 0.0001
                || snapshot.distanceAlongRouteKm > 0.0001
                || snapshot.distanceTravelledMeters > 0.5)) {
            return JourneyStatus.WAITING_FOR_DEPARTURE;
        }
        return JourneyStatus.WAITING_AT_ORIGIN;
    }

    /**
     * Applies Keep Interrupted / Discard to exactly one trip row. Trip-owned stop logs and
     * telemetry are intentionally retained (not deleted), and no route/bus/stop rows are
     * touched. Completed or already-cancelled trips are never rewritten.
     */
    public static boolean applyResolution(
            @Nullable TripEntity trip,
            @NonNull JourneyStatus targetStatus) {
        if (trip == null) {
            return false;
        }
        if (targetStatus != JourneyStatus.INTERRUPTED && targetStatus != JourneyStatus.CANCELLED) {
            throw new IllegalArgumentException("Unsupported recovery resolution: " + targetStatus);
        }
        JourneyStatus current = trip.getEffectiveStatus();
        if (current == JourneyStatus.COMPLETED || current == JourneyStatus.CANCELLED) {
            return false;
        }
        JourneyOutcome targetOutcome = targetStatus == JourneyStatus.CANCELLED
                ? JourneyOutcome.CANCELLED : JourneyOutcome.INTERRUPTED;
        if (current == targetStatus
                && trip.getEffectiveOutcome() == targetOutcome
                && trip.alightingStopId == null
                && trip.actualAlightingMillis == null
                && trip.actualCompletionMillis == null
                && trip.actualArrivalMillis == null
                && trip.arrivalDeviationMinutes == null) {
            return false;
        }
        trip.journeyStatus = targetStatus;
        trip.journeyOutcome = targetOutcome;
        trip.alightingStopId = null;
        trip.actualAlightingMillis = null;
        trip.actualCompletionMillis = null;
        trip.actualArrivalMillis = null;
        trip.arrivalDeviationMinutes = null;
        return true;
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.trim().isEmpty();
    }
}
