package com.titandev.runtime.ui.timeline;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.TripState;
import com.titandev.runtime.tracking.TrackingSessionStore;

import java.util.Locale;

/**
 * Pure-Java formatting and state classification helpers for the UI-02 Live Timeline.
 * No Android resources or Context are referenced so the logic is unit-testable on the JVM.
 */
final class TimelinePresentation {

    /** Minimum live-vs-baseline difference that is reported as a delay. */
    static final long DELAY_TOLERANCE_SEC = 60L;
    static final long LATE_TOLERANCE_MILLIS = 60_000L;
    /** Real along-route distance within which the next main stop counts as "Near". */
    static final double NEAR_NEXT_STOP_KM = 0.2;

    private TimelinePresentation() {
    }

    /**
     * Delay/early classification uses displayed clock minutes (the timeline shows HH:mm):
     * arriving in the same minute as the baseline is on time, and the next clock minute is a
     * delay of at least 1 minute.
     */
    private static int minuteBucket(long millis) {
        return (int) Math.floorDiv(millis, 60_000L);
    }

    static int delayMinutesBetween(long baselineMillis, long liveMillis) {
        return minuteBucket(liveMillis) - minuteBucket(baselineMillis);
    }

    static boolean isReachLate(@Nullable TimelineViewModel.TimelineStopItem item) {
        if (item == null || item.liveStop == null) {
            return false;
        }
        long baselineReach = baselineReachForComparison(item);
        long liveReach = item.liveStop.liveReachMillis;
        return liveReach > 0L && baselineReach > 0L
                && delayMinutesBetween(baselineReach, liveReach) > 0;
    }

    static boolean isLeaveLate(@Nullable TimelineViewModel.TimelineStopItem item) {
        if (item == null || item.liveStop == null) {
            return false;
        }
        long baselineLeave = baselineLeaveForComparison(item);
        long liveLeave = item.liveStop.liveLeaveMillis;
        return liveLeave > 0L && baselineLeave > 0L
                && delayMinutesBetween(baselineLeave, liveLeave) > 0;
    }

    /**
     * True only when a real live stop snapshot projects an arrival/departure later than the
     * immutable baseline in a later displayed minute. Idle preview rows never become late.
     */
    static boolean isStopLate(@Nullable TimelineViewModel.TimelineStopItem item) {
        return isReachLate(item) || isLeaveLate(item);
    }

    static boolean isEarly(@Nullable TimelineViewModel.TimelineStopItem item) {
        if (item == null || item.liveStop == null) {
            return false;
        }
        TrackingSessionStore.LiveStopSnapshot live = item.liveStop;
        long baselineReach = baselineReachForComparison(item);
        long baselineLeave = baselineLeaveForComparison(item);
        boolean reachEarly = live.liveReachMillis > 0L && baselineReach > 0L
                && delayMinutesBetween(baselineReach, live.liveReachMillis) < 0;
        boolean leaveEarly = live.liveLeaveMillis > 0L && baselineLeave > 0L
                && delayMinutesBetween(baselineLeave, live.liveLeaveMillis) < 0;
        return reachEarly || leaveEarly;
    }

    /**
     * Compares live projections against the baseline actually displayed in the timeline row.
     * The live snapshot carries the raw map-baseline clock, while the visible baseline column
     * uses the service-class-adjusted prediction; falling back to the snapshot baseline only
     * when no prediction baseline exists keeps timing colours honest.
     */
    private static long baselineReachForComparison(
            @NonNull TimelineViewModel.TimelineStopItem item) {
        if (item.prediction != null && item.prediction.baselineReachMillis > 0L) {
            return item.prediction.baselineReachMillis;
        }
        return item.liveStop != null ? item.liveStop.baselineReachMillis : 0L;
    }

    private static long baselineLeaveForComparison(
            @NonNull TimelineViewModel.TimelineStopItem item) {
        if (item.prediction != null && item.prediction.baselineLeaveMillis > 0L) {
            return item.prediction.baselineLeaveMillis;
        }
        return item.liveStop != null ? item.liveStop.baselineLeaveMillis : 0L;
    }

    @NonNull
    static String formatDelayDetail(long accumulatedDelaySec) {
        long sec = Math.max(0L, accumulatedDelaySec);
        if (sec >= DELAY_TOLERANCE_SEC) {
            return "Delayed by " + Math.max(1L, Math.round(sec / 60.0)) + " min";
        }
        return "On time";
    }

    @NonNull
    static String formatDelayOrEarly(long delaySec) {
        if (delaySec >= DELAY_TOLERANCE_SEC) {
            return "Delayed by " + Math.max(1L, Math.round(delaySec / 60.0)) + " min";
        }
        if (delaySec <= -DELAY_TOLERANCE_SEC) {
            return Math.max(1L, Math.round(Math.abs(delaySec) / 60.0)) + " min early";
        }
        return "On time";
    }

    @NonNull
    static String formatDelayOrEarlyMinutes(int delayMinutes) {
        if (delayMinutes > 0) {
            return "Delayed by " + delayMinutes + " min";
        }
        if (delayMinutes < 0) {
            return Math.abs(delayMinutes) + " min early";
        }
        return "On time";
    }

    @NonNull
    static String formatKm(double km) {
        if (!Double.isFinite(km) || km < 0.0) {
            return "-- km";
        }
        return String.format(Locale.US, "%.1f km", km);
    }

    @NonNull
    static String formatKmNumber(double km) {
        return String.format(Locale.US, "%.1f", Math.max(0.0, km));
    }

    @NonNull
    static String formatRemainingToDestination(double remainingMeters) {
        double km = Double.isFinite(remainingMeters) ? Math.max(0.0, remainingMeters / 1000.0) : 0.0;
        return String.format(Locale.US, "%.1f km to destination", km);
    }

    @NonNull
    static String formatDistanceAway(double distanceMeters) {
        if (!Double.isFinite(distanceMeters) || distanceMeters < 0.0) {
            return "Distance unavailable";
        }
        return String.format(Locale.US, "%.1f km away", distanceMeters / 1000.0);
    }

    @NonNull
    static String formatDistanceAwayEstimated(double distanceMeters) {
        if (!Double.isFinite(distanceMeters) || distanceMeters < 0.0) {
            return "Distance unavailable";
        }
        return String.format(Locale.US, "%.1f km away (est.)", distanceMeters / 1000.0);
    }

    @NonNull
    static String formatHaltedDuration(long haltedSec) {
        long sec = Math.max(0L, haltedSec);
        if (sec < 60L) {
            return "Halted just now";
        }
        return "Halted " + Math.round(sec / 60.0) + " min";
    }

    static boolean isHaltAlertTone(@Nullable String haltContext) {
        return haltContext != null && haltContext.startsWith("Halted");
    }

    /** Approved product state labels for the bottom panel. */
    enum PanelStateKind {
        NEAR,
        ARRIVED,
        AT,
        DEPARTED,
        PASSING_BY
    }

    /**
     * Formats one of the five approved live-state labels. The stop name is optional; when it is
     * missing the label stays honest without inventing a stop name.
     */
    @NonNull
    static String formatApprovedState(@NonNull PanelStateKind kind, @Nullable String stopName) {
        String name = stopName != null ? stopName.trim() : "";
        switch (kind) {
            case ARRIVED:
                return name.isEmpty() ? "Arrived" : "Arrived " + name;
            case AT:
                return name.isEmpty() ? "At stop" : "At " + name;
            case DEPARTED:
                return name.isEmpty() ? "Departed" : "Departed " + name;
            case PASSING_BY:
                return name.isEmpty() ? "Passing by" : "Passing by " + name;
            case NEAR:
            default:
                return name.isEmpty() ? "Near stop" : "Near " + name;
        }
    }

    /**
     * Derives the monotonic bottom-panel live-state label from the actual stop presence
     * evidence in the snapshot. It avoids reverting to "Near X" while dwelling at X, avoids
     * repeating "Departed X" after an observed passing stop between X and the next main stop,
     * and shows a distinct "Arrived X" moment before "At X" when a vehicle reaches a mapped
     * main stop.
     */
    @NonNull
    static String formatPanelStateLabel(@NonNull TimelineViewModel.TimelineUiState state) {
        int count = state.stops.size();
        if (count == 0) {
            return formatApprovedState(PanelStateKind.NEAR, null);
        }
        int active = activeIndex(state);
        String currentName = active >= 0 ? stopName(state, active) : "";
        String originName = stopName(state, 0);
        String finalName = stopName(state, count - 1);
        boolean completed = state.journeyStatus == JourneyStatus.COMPLETED;
        boolean partial = isPartialCompleted(state);
        boolean idle = !state.isTracking && !state.isVerifying && !completed
                && state.journeyStatus != JourneyStatus.INTERRUPTED;
        boolean paused = state.isPaused || state.journeyStatus == JourneyStatus.PAUSED;

        if (idle) {
            return formatApprovedState(PanelStateKind.AT, originName);
        }
        if (completed) {
            int endIndex = partial && active >= 0 ? active : count - 1;
            return formatApprovedState(PanelStateKind.ARRIVED, stopName(state, endIndex));
        }
        if (state.journeyStatus == JourneyStatus.INTERRUPTED) {
            return formatApprovedState(PanelStateKind.NEAR,
                    currentName.isEmpty() ? finalName : currentName);
        }
        if (state.isVerifying) {
            return formatApprovedState(PanelStateKind.AT,
                    currentName.isEmpty() ? originName : currentName);
        }
        if (paused) {
            String pausedName = currentName.isEmpty() ? originName : currentName;
            return formatApprovedState(state.liveState == TripState.ARRIVED
                            ? PanelStateKind.ARRIVED : PanelStateKind.AT,
                    pausedName);
        }
        if (state.offRoute) {
            return formatApprovedState(PanelStateKind.NEAR,
                    currentName.isEmpty() ? finalName : currentName);
        }
        if (state.liveState == TripState.ARRIVAL_PENDING) {
            return formatApprovedState(PanelStateKind.NEAR, finalName);
        }
        if (state.liveState == TripState.ARRIVED) {
            return formatApprovedState(PanelStateKind.ARRIVED, finalName);
        }
        if (active < 0 || active >= count) {
            return formatApprovedState(PanelStateKind.NEAR, finalName);
        }
        TimelineViewModel.TimelineStopItem activeItem = state.stops.get(active);
        boolean activeMain = isMainStop(activeItem);
        boolean insideActiveStop = isReachedNotLeft(activeItem);

        if (insideActiveStop) {
            if (!activeMain) {
                return formatApprovedState(PanelStateKind.PASSING_BY, currentName);
            }
            if (active == count - 1) {
                // Destination arrival is confirmed separately (ARRIVED/completed); keep the
                // approved "Near {destination}" state for pending arrival rather than flickering.
                return formatApprovedState(PanelStateKind.NEAR, finalName);
            }
            if (active == 0) {
                return isMovingAtStop(state.liveState)
                        ? formatApprovedState(PanelStateKind.DEPARTED, originName)
                        : formatApprovedState(PanelStateKind.AT, originName);
            }
            return isMovingAtStop(state.liveState)
                    ? formatApprovedState(PanelStateKind.ARRIVED, currentName)
                    : formatApprovedState(PanelStateKind.AT, currentName);
        }

        if (!activeMain) {
            int previousMain = previousMainIndex(state.stops, active);
            if (previousMain >= 0 && shouldShowDepartedMain(state, previousMain, active)) {
                return formatApprovedState(PanelStateKind.DEPARTED,
                        stopName(state, previousMain));
            }
            return formatApprovedState(PanelStateKind.PASSING_BY, currentName);
        }

        if (active == 0) {
            if (state.liveState == TripState.WAITING) {
                return formatApprovedState(PanelStateKind.AT, originName);
            }
            return state.isTracking
                    ? formatApprovedState(PanelStateKind.DEPARTED, originName)
                    : formatApprovedState(PanelStateKind.NEAR, originName);
        }

        int previousMain = previousMainIndex(state.stops, active);
        if (previousMain >= 0 && shouldShowDepartedMain(state, previousMain, active)) {
            if (isNearActiveMainStop(state, activeItem)) {
                return formatApprovedState(PanelStateKind.NEAR, currentName);
            }
            return formatApprovedState(PanelStateKind.DEPARTED,
                    stopName(state, previousMain));
        }
        return formatApprovedState(PanelStateKind.NEAR, currentName);
    }

    /**
     * Stateful monotonic guard for the bottom-panel label at observed main-stop visits.
     * It guarantees the approved "Near X -> Arrived X -> At X" order even when the first
     * fix inside the geofence is already stationary, holds "At X" through a prolonged dwell
     * or transient stop-presence flicker, and never regresses to "Near X", "Arrived X" or a
     * previously departed stop while the same active stop visit is still current. The guard
     * resets whenever the active stop, stop identity or tracking session changes.
     */
    static final class PanelStateNarrator {
        private int lastActiveStopIndex = Integer.MIN_VALUE;
        private long lastTripId = Long.MIN_VALUE;
        @Nullable
        private String lastStopId;
        private boolean arrivedEmitted;
        private boolean atEmitted;

        @NonNull
        String resolve(@NonNull TimelineViewModel.TimelineUiState state) {
            int active = activeIndex(state);
            String stopId = active >= 0 ? state.stops.get(active).stop.stopId : null;
            boolean activeChanged = active != lastActiveStopIndex
                    || !equal(stopId, lastStopId);
            if (state.tripId != lastTripId || activeChanged) {
                lastTripId = state.tripId;
                lastActiveStopIndex = active;
                lastStopId = stopId;
                arrivedEmitted = false;
                atEmitted = false;
            }
            String candidate = formatPanelStateLabel(state);
            int count = state.stops.size();
            if (active < 0 || active >= count) {
                return candidate;
            }
            TimelineViewModel.TimelineStopItem activeItem = state.stops.get(active);
            TrackingSessionStore.LiveStopSnapshot live = activeItem.liveStop;
            boolean observedReach = live != null
                    && live.hasObservedReach && !live.passageInferred;
            boolean liveMainVisit = state.isTracking
                    && !state.isVerifying
                    && state.journeyStatus != JourneyStatus.COMPLETED
                    && state.journeyStatus != JourneyStatus.CANCELLED
                    && state.journeyStatus != JourneyStatus.INTERRUPTED
                    && state.journeyStatus != JourneyStatus.PENDING_LOCATION_VERIFICATION
                    && active > 0
                    && active < count - 1
                    && isMainStop(activeItem)
                    && (observedReach || arrivedEmitted || atEmitted);
            if (!liveMainVisit) {
                return candidate;
            }
            String name = stopName(state, active);
            String arrivedLabel = formatApprovedState(PanelStateKind.ARRIVED, name);
            String atLabel = formatApprovedState(PanelStateKind.AT, name);
            if (atEmitted) {
                return atLabel;
            }
            if (arrivedEmitted) {
                if (atLabel.equals(candidate)) {
                    atEmitted = true;
                    return atLabel;
                }
                return arrivedLabel;
            }
            if (arrivedLabel.equals(candidate)) {
                arrivedEmitted = true;
                return arrivedLabel;
            }
            if (atLabel.equals(candidate)) {
                arrivedEmitted = true;
                return arrivedLabel;
            }
            return candidate;
        }

        private static boolean equal(@Nullable String a, @Nullable String b) {
            return a == null ? b == null : a.equals(b);
        }
    }

    private static int activeIndex(@NonNull TimelineViewModel.TimelineUiState state) {
        return state.currentStopIndex >= 0 && state.currentStopIndex < state.stops.size()
                ? state.currentStopIndex : -1;
    }

    private static boolean isPartialCompleted(
            @NonNull TimelineViewModel.TimelineUiState state) {
        int count = state.stops.size();
        int active = activeIndex(state);
        return state.journeyStatus == JourneyStatus.COMPLETED
                && count > 1 && active >= 0 && active < count - 1;
    }

    @NonNull
    private static String stopName(
            @NonNull TimelineViewModel.TimelineUiState state, int index) {
        if (index < 0 || index >= state.stops.size()) {
            return "";
        }
        String name = state.stops.get(index).stop.stopName;
        return name != null ? name.trim() : "";
    }

    private static boolean isMainStop(
            @NonNull TimelineViewModel.TimelineStopItem item) {
        return (item.routeStop != null && item.routeStop.isMainStop)
                || item.stop.stopType == com.titandev.runtime.domain.StopType.STAND;
    }

    private static boolean isReachedNotLeft(
            @Nullable TimelineViewModel.TimelineStopItem item) {
        if (item == null || item.liveStop == null) {
            return false;
        }
        TrackingSessionStore.LiveStopSnapshot live = item.liveStop;
        return live.hasObservedReach && !live.hasObservedLeave && !live.passageInferred;
    }

    private static boolean hasVisitedEvidence(
            @Nullable TimelineViewModel.TimelineStopItem item) {
        if (item == null || item.liveStop == null) {
            return false;
        }
        TrackingSessionStore.LiveStopSnapshot live = item.liveStop;
        return live.hasObservedReach || live.hasObservedLeave || live.passageInferred;
    }

    /** Moving (not dwelling/halted) analyzer states while still inside a stop geofence. */
    private static boolean isMovingAtStop(@NonNull TripState state) {
        return state == TripState.APPROACHING_STOP
                || state == TripState.MOVING
                || state == TripState.CREEPING_CONGESTION;
    }

    private static int previousMainIndex(
            @NonNull java.util.List<TimelineViewModel.TimelineStopItem> stops,
            int beforeIndex) {
        for (int i = Math.min(beforeIndex - 1, stops.size() - 1); i >= 0; i--) {
            if (isMainStop(stops.get(i))) {
                return i;
            }
        }
        return -1;
    }

    /**
     * True while the bus is still on the leg that departed {@code previousMain}, before any
     * passing stop on that leg has been visited/passed. Once a passing stop is passed the
     * "Departed X" label must not reappear later.
     */
    private static boolean shouldShowDepartedMain(
            @NonNull TimelineViewModel.TimelineUiState state,
            int previousMain,
            int active) {
        TimelineViewModel.TimelineStopItem mainItem = state.stops.get(previousMain);
        if (!hasVisitedEvidence(mainItem)) {
            return false;
        }
        for (int i = previousMain + 1; i < active && i < state.stops.size(); i++) {
            if (!isMainStop(state.stops.get(i)) && hasVisitedEvidence(state.stops.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isNearActiveMainStop(
            @NonNull TimelineViewModel.TimelineUiState state,
            @NonNull TimelineViewModel.TimelineStopItem activeItem) {
        double activeKm = activeItem.routeStop != null
                ? activeItem.routeStop.distanceFromOriginKm : Double.NaN;
        double alongKm = state.distanceAlongRouteKm;
        if (Double.isFinite(activeKm) && activeKm > 0.0
                && Double.isFinite(alongKm) && alongKm > 0.0) {
            return activeKm - alongKm <= NEAR_NEXT_STOP_KM;
        }
        return state.liveState == TripState.APPROACHING_STOP;
    }

    /**
     * Signed baseline-vs-live difference in seconds for a stop item: positive means later than
     * the displayed baseline, negative means earlier, and {@code null} means no honest comparison
     * exists (no live projection or no baseline clock). Reach is preferred over leave so the
     * final arrival time drives the diff, matching the bottom panel "Arrival by" clock.
     */
    @Nullable
    static Long baselineVsLiveDelaySec(@Nullable TimelineViewModel.TimelineStopItem item) {
        if (item == null || item.liveStop == null) {
            return null;
        }
        TrackingSessionStore.LiveStopSnapshot live = item.liveStop;
        long baselineReach = baselineReachForComparison(item);
        long baselineLeave = baselineLeaveForComparison(item);
        if (live.liveReachMillis > 0L && baselineReach > 0L) {
            return Math.round((live.liveReachMillis - baselineReach) / 1000.0);
        }
        if (live.liveLeaveMillis > 0L && baselineLeave > 0L) {
            return Math.round((live.liveLeaveMillis - baselineLeave) / 1000.0);
        }
        return null;
    }

    /**
     * Signed displayed-minute difference for a stop: positive means later clock minute than
     * the baseline, negative means earlier, and {@code null} means no honest comparison exists.
     */
    @Nullable
    static Integer baselineVsLiveDelayMinutes(@Nullable TimelineViewModel.TimelineStopItem item) {
        if (item == null || item.liveStop == null) {
            return null;
        }
        TrackingSessionStore.LiveStopSnapshot live = item.liveStop;
        long baselineReach = baselineReachForComparison(item);
        long baselineLeave = baselineLeaveForComparison(item);
        if (live.liveReachMillis > 0L && baselineReach > 0L) {
            return delayMinutesBetween(baselineReach, live.liveReachMillis);
        }
        if (live.liveLeaveMillis > 0L && baselineLeave > 0L) {
            return delayMinutesBetween(baselineLeave, live.liveLeaveMillis);
        }
        return null;
    }

    /** 1 when late in a later displayed minute, -1 when earlier, 0 otherwise/unknown. */
    static int delayComparison(@Nullable TimelineViewModel.TimelineStopItem item) {
        Integer diffMin = baselineVsLiveDelayMinutes(item);
        if (diffMin == null) {
            return 0;
        }
        if (diffMin > 0) {
            return 1;
        }
        if (diffMin < 0) {
            return -1;
        }
        return 0;
    }

    /**
     * Builds the passing-group label ("N passing stops · X km" when real route distance
     * is available, otherwise just the count). Singular/plural is handled honestly.
     */
    @NonNull
    static String formatPassingGroupLabel(int count, double spanKm) {
        String countText;
        if (count == 1) {
            countText = "1 passing stop";
        } else {
            countText = count + " passing stops";
        }
        if (Double.isFinite(spanKm) && spanKm > 0.0) {
            return countText + " \u00b7 " + formatKmNumber(spanKm) + " km";
        }
        return countText;
    }
}
