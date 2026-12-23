package com.titandev.runtime.data.local;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.tracking.TrackingRecoveryStore;
import com.titandev.runtime.tracking.TrackingSessionStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Single predicate deciding whether a saved route is still in use by an active, paused, waiting
 * or recoverable journey/session. Route geometry and ordered-stop edits/deletes must consult this
 * predicate instead of screen-open state.
 *
 * <p>Evidence comes from persisted recoverable trip statuses, persisted pending recovery
 * snapshots (including interrupted trips awaiting a recovery decision) and the live tracking
 * session snapshot. Terminal completed/cancelled/interrupted-resolved trips and finalized
 * sessions do not block unrelated or later route changes.</p>
 */
public final class RouteUsageGuard {

    private RouteUsageGuard() {
    }

    /**
     * Context-aware evaluation used by production repositories. Reads all persisted sources and
     * delegates to the pure predicate below.
     */
    public static boolean isRouteInUse(
            @Nullable Context context,
            @NonNull AppDatabase database,
            @Nullable String routeId) {
        if (isBlank(routeId)) {
            return false;
        }
        List<TripEntity> recoverableTrips = database.tripDao().getRecoverableTripsSync();
        List<TrackingRecoveryStore.RecoveryState> pendingRecoveries =
                Collections.emptyList();
        Map<Long, String> recoveryTripRoutes = new HashMap<>();
        if (context != null) {
            TrackingRecoveryStore.LoadResult load =
                    TrackingRecoveryStore.loadPendingRecoveries(context);
            pendingRecoveries = load.pendingStates;
            for (TrackingRecoveryStore.RecoveryState state : pendingRecoveries) {
                if (state == null || state.tripId <= 0L) {
                    continue;
                }
                TripEntity trip = database.tripDao().getByIdSync(state.tripId);
                if (trip != null && !isBlank(trip.routeId)) {
                    recoveryTripRoutes.put(state.tripId, trip.routeId.trim());
                }
            }
        }
        return isRouteInUse(
                routeId,
                recoverableTrips,
                pendingRecoveries,
                recoveryTripRoutes,
                TrackingSessionStore.getCurrentSnapshot());
    }

    /**
     * Pure predicate over already-loaded usage evidence.
     */
    public static boolean isRouteInUse(
            @Nullable String routeId,
            @Nullable List<TripEntity> recoverableTrips,
            @Nullable List<TrackingRecoveryStore.RecoveryState> pendingRecoveries,
            @Nullable Map<Long, String> recoveryTripRoutes,
            @Nullable TrackingSessionStore.LiveSnapshot liveSnapshot) {
        String target = trim(routeId);
        if (target.isEmpty()) {
            return false;
        }
        if (recoverableTrips != null) {
            List<TripEntity> safeTrips = new ArrayList<>(recoverableTrips);
            for (TripEntity trip : safeTrips) {
                if (trip != null
                        && trip.getEffectiveStatus().isRecoverable()
                        && target.equals(trim(trip.routeId))) {
                    return true;
                }
            }
        }
        if (pendingRecoveries != null) {
            for (TrackingRecoveryStore.RecoveryState state : pendingRecoveries) {
                if (state == null || !state.isPendingDecision()) {
                    continue;
                }
                if (target.equals(trim(state.routeId))) {
                    return true;
                }
                if (recoveryTripRoutes != null
                        && target.equals(trim(recoveryTripRoutes.get(state.tripId)))) {
                    return true;
                }
            }
        }
        if (liveSnapshot != null
                && !liveSnapshot.finalized
                && target.equals(trim(liveSnapshot.routeId))
                && (liveSnapshot.journeyStatus.isRecoverable()
                || liveSnapshot.isTracking
                || liveSnapshot.isPaused)) {
            return true;
        }
        return false;
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.trim().isEmpty();
    }

    @NonNull
    private static String trim(@Nullable String value) {
        return value == null ? "" : value.trim();
    }
}
