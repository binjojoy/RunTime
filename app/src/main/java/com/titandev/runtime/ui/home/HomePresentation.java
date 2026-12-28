package com.titandev.runtime.ui.home;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.model.JourneySuggestionRow;
import com.titandev.runtime.data.local.model.TripHistoryRow;
import com.titandev.runtime.domain.EtaPredictionEngine;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ScheduleEvidence;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.domain.TrackingQuality;
import com.titandev.runtime.domain.TripAnalytics;
import com.titandev.runtime.domain.TripArrivalStatus;
import com.titandev.runtime.ui.history.HistoryFormats;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java UI-04 Home presentation rules: live-trip card variants, honest local schedule
 * evidence selection, recent journey rows and suggested-journey visibility.
 *
 * <p>No Android resources or Context are referenced so the logic is unit-testable on the JVM.
 * Nothing here invents route, stop, departure or arrival data: every value comes from the
 * supplied Room entities/snapshot or is explicitly unavailable.</p>
 */
public final class HomePresentation {

    /** How many recent journeys the Home card shows; the full list lives in History. */
    public static final int RECENT_JOURNEY_LIMIT = 2;

    private static final int MINUTES_PER_DAY = 24 * 60;
    private static final long DELAY_TOLERANCE_SEC = 60L;
    /** Matches CompassPresentation.MAX_FIX_AGE_MILLIS: older fixes are treated as weak GPS. */
    private static final long MAX_FIX_AGE_MILLIS = 15_000L;
    private static final long MAX_FUTURE_FIX_SKEW_MILLIS = 5_000L;

    private HomePresentation() {
    }

    // ---------------------------------------------------------------------------------------
    // Live trip card
    // ---------------------------------------------------------------------------------------

    public enum LiveCardKind {
        NONE,
        TRACKING,
        PAUSED,
        WAITING,
        STALE,
        SIMULATED
    }

    public enum LiveIcon {
        SENSORS,
        PAUSE_CIRCLE,
        MY_LOCATION,
        GPS_OFF,
        SCIENCE,
        ARROW_FORWARD
    }

    public enum LiveTone {
        PRIMARY,
        ON_SURFACE,
        ON_SURFACE_VARIANT,
        ERROR_TEXT,
        ON_SECONDARY_CONTAINER
    }

    public enum LiveCardSurface {
        PRIMARY_CONTAINER_25,
        SURFACE_CONTAINER,
        ALERT_SURFACE,
        SECONDARY_CONTAINER_70
    }

    public enum MetaTextStyle {
        LABEL_MD,
        LABEL_SM,
        NUM_SM
    }

    public static final class LiveInput {
        public boolean hasSnapshot;
        public boolean isTracking;
        public boolean isPaused;
        @NonNull
        public JourneyStatus journeyStatus = JourneyStatus.CANCELLED;
        public boolean finalized;
        @NonNull
        public TrackingQuality trackingQuality = TrackingQuality.OK;
        public boolean gpsAvailable = true;
        /** Last reported horizontal accuracy in metres; 0 means unknown. */
        public double gpsAccuracyMeters;
        public boolean simulated;
        public long accumulatedDelaySec;
        public long timestampMillis;
        public long nowMillis;
        public long currentLocationTimestampMillis;
        public String routeTitle = "";
        public String originStopName = "";
        public String currentStopName = "";
        public String nextStopName = "";
        public long nextStopEtaMillis;
    }

    public static final class LiveCardContent {
        public final LiveCardKind kind;
        public final String statusLabel;
        public final String metaText;
        public final MetaTextStyle metaStyle;
        public final String routeTitle;
        public final String detailText;
        public final String ctaLabel;
        public final LiveIcon statusIcon;
        public final LiveIcon ctaIcon;
        public final LiveTone statusTone;
        public final LiveTone metaTone;
        public final LiveCardSurface surface;

        private LiveCardContent(
                LiveCardKind kind,
                String statusLabel,
                String metaText,
                MetaTextStyle metaStyle,
                String routeTitle,
                String detailText,
                String ctaLabel,
                LiveIcon statusIcon,
                LiveIcon ctaIcon,
                LiveTone statusTone,
                LiveTone metaTone,
                LiveCardSurface surface) {
            this.kind = kind;
            this.statusLabel = statusLabel;
            this.metaText = metaText;
            this.metaStyle = metaStyle;
            this.routeTitle = routeTitle;
            this.detailText = detailText;
            this.ctaLabel = ctaLabel;
            this.statusIcon = statusIcon;
            this.ctaIcon = ctaIcon;
            this.statusTone = statusTone;
            this.metaTone = metaTone;
            this.surface = surface;
        }
    }

    @NonNull
    public static LiveCardContent evaluateLive(@Nullable LiveInput input,
                                               @Nullable ZoneId zoneId) {
        LiveInput in = input != null ? input : new LiveInput();
        ZoneId zone = zoneId != null ? zoneId : ZoneId.systemDefault();
        boolean active = in.hasSnapshot
                && !in.finalized
                && in.journeyStatus != null
                && in.journeyStatus.isRecoverable();
        if (!active) {
            return new LiveCardContent(
                    LiveCardKind.NONE, "", "", MetaTextStyle.LABEL_MD, "",
                    "", "", LiveIcon.SENSORS, LiveIcon.SENSORS,
                    LiveTone.ON_SURFACE_VARIANT, LiveTone.ON_SURFACE_VARIANT,
                    LiveCardSurface.SURFACE_CONTAINER);
        }

        String routeTitle = trimToEmpty(in.routeTitle);
        if (routeTitle.isEmpty()) {
            routeTitle = "Saved route";
        }
        String currentStop = trimToEmpty(in.currentStopName);
        String nextStop = trimToEmpty(in.nextStopName);

        // Developer simulation is checked first so a synthetic trip is always labeled honestly,
        // even when paused or waiting.
        if (in.simulated) {
            String detail;
            if (!currentStop.isEmpty()) {
                detail = "Simulated stop: " + currentStop + " \u00b7 Not a recorded journey";
            } else if (!nextStop.isEmpty()) {
                detail = "Simulated stop: " + nextStop + " \u00b7 Not a recorded journey";
            } else {
                detail = "Simulated trip \u00b7 Not a recorded journey";
            }
            return new LiveCardContent(
                    LiveCardKind.SIMULATED,
                    "Simulation",
                    "Developer mode",
                    MetaTextStyle.LABEL_SM,
                    routeTitle,
                    detail,
                    "Return to simulation",
                    LiveIcon.SCIENCE,
                    LiveIcon.SCIENCE,
                    LiveTone.ON_SECONDARY_CONTAINER,
                    LiveTone.ON_SURFACE_VARIANT,
                    LiveCardSurface.SECONDARY_CONTAINER_70);
        }

        boolean paused = in.isPaused || in.journeyStatus == JourneyStatus.PAUSED;
        if (paused) {
            String meta = in.timestampMillis > 0L
                    ? formatClock(Instant.ofEpochMilli(in.timestampMillis)
                            .atZone(zone))
                    : "Paused";
            String detail = currentStop.isEmpty()
                    ? "GPS recording paused"
                    : "Last known at " + currentStop + " \u00b7 GPS recording paused";
            return new LiveCardContent(
                    LiveCardKind.PAUSED,
                    "Trip paused",
                    meta,
                    MetaTextStyle.NUM_SM,
                    routeTitle,
                    detail,
                    "Return to trip",
                    LiveIcon.PAUSE_CIRCLE,
                    LiveIcon.ARROW_FORWARD,
                    LiveTone.ON_SURFACE,
                    LiveTone.ON_SURFACE_VARIANT,
                    LiveCardSurface.SURFACE_CONTAINER);
        }

        boolean waiting = in.journeyStatus == JourneyStatus.PENDING_LOCATION_VERIFICATION
                || in.journeyStatus == JourneyStatus.WAITING_AT_ORIGIN
                || in.journeyStatus == JourneyStatus.WAITING_FOR_DEPARTURE
                || !in.isTracking;
        if (waiting) {
            String origin = trimToEmpty(in.originStopName);
            String detail = origin.isEmpty()
                    ? "Checking movement"
                    : "Origin: " + origin + " \u00b7 Checking movement";
            return new LiveCardContent(
                    LiveCardKind.WAITING,
                    "Verifying location",
                    "Waiting for departure",
                    MetaTextStyle.LABEL_SM,
                    routeTitle,
                    detail,
                    "Return to trip",
                    LiveIcon.MY_LOCATION,
                    LiveIcon.ARROW_FORWARD,
                    LiveTone.PRIMARY,
                    LiveTone.ON_SURFACE_VARIANT,
                    LiveCardSurface.SURFACE_CONTAINER);
        }

        boolean accuracyWeak = Double.isNaN(in.gpsAccuracyMeters)
                || in.gpsAccuracyMeters > 100.0;
        boolean stale = !in.gpsAvailable
                || in.trackingQuality == TrackingQuality.GPS_UNAVAILABLE
                || in.trackingQuality == TrackingQuality.RECOVERY_PENDING
                || accuracyWeak
                || isFixStale(in.nowMillis, in.currentLocationTimestampMillis);
        if (stale) {
            String meta = formatUpdatedAgo(
                    in.nowMillis > 0L ? in.nowMillis : in.timestampMillis,
                    in.currentLocationTimestampMillis);
            String detail = currentStop.isEmpty()
                    ? "Arrival estimate paused"
                    : "Last at " + currentStop + " \u00b7 Arrival estimate paused";
            return new LiveCardContent(
                    LiveCardKind.STALE,
                    "Weak GPS signal",
                    meta,
                    MetaTextStyle.NUM_SM,
                    routeTitle,
                    detail,
                    "Return to live trip",
                    LiveIcon.GPS_OFF,
                    LiveIcon.SENSORS,
                    LiveTone.ERROR_TEXT,
                    LiveTone.ERROR_TEXT,
                    LiveCardSurface.ALERT_SURFACE);
        }

        boolean delayed = in.accumulatedDelaySec >= DELAY_TOLERANCE_SEC;
        String meta = delayed
                ? "Delayed by " + Math.max(1L, Math.round(in.accumulatedDelaySec / 60.0)) + " min"
                : "On time";
        String detail;
        if (!currentStop.isEmpty() && !nextStop.isEmpty()) {
            detail = "At " + currentStop + " \u00b7 Next: " + nextStop
                    + formatEtaSuffix(in.nextStopEtaMillis, zone);
        } else if (!currentStop.isEmpty()) {
            detail = "At " + currentStop;
        } else if (!nextStop.isEmpty()) {
            detail = "Next: " + nextStop + formatEtaSuffix(in.nextStopEtaMillis, zone);
        } else {
            detail = "Tracking live";
        }
        return new LiveCardContent(
                LiveCardKind.TRACKING,
                "Live trip",
                meta,
                MetaTextStyle.LABEL_MD,
                routeTitle,
                detail,
                "Return to live trip",
                LiveIcon.SENSORS,
                LiveIcon.SENSORS,
                LiveTone.PRIMARY,
                delayed ? LiveTone.ERROR_TEXT : LiveTone.ON_SURFACE_VARIANT,
                LiveCardSurface.PRIMARY_CONTAINER_25);
    }

    private static boolean isFixStale(long nowMillis, long lastFixMillis) {
        if (lastFixMillis <= 0L) {
            return true;
        }
        if (nowMillis <= 0L) {
            return false;
        }
        long age = nowMillis - lastFixMillis;
        if (age < -MAX_FUTURE_FIX_SKEW_MILLIS) {
            return true;
        }
        return age > MAX_FIX_AGE_MILLIS;
    }

    @NonNull
    private static String formatEtaSuffix(long etaMillis, @NonNull ZoneId zone) {
        if (etaMillis <= 0L) {
            return "";
        }
        return " \u00b7 " + formatClock(Instant.ofEpochMilli(etaMillis).atZone(zone));
    }

    @NonNull
    public static String formatUpdatedAgo(long nowMillis, long lastFixMillis) {
        if (lastFixMillis <= 0L || nowMillis < lastFixMillis) {
            return "Waiting for GPS fix";
        }
        long minutes = (nowMillis - lastFixMillis) / 60_000L;
        if (minutes < 1L) {
            return "Updated just now";
        }
        return "Updated " + minutes + " min ago";
    }

    // ---------------------------------------------------------------------------------------
    // Schedule for now
    // ---------------------------------------------------------------------------------------

    public enum ScheduleEvidenceKind {
        USUAL,
        LEARNED,
        PREDICTED
    }

    public enum ScheduleSectionState {
        CARD,
        EMPTY,
        LOCATION_NEEDED
    }

    public static final class ScheduleInput {
        public List<RouteEntity> routes = Collections.emptyList();
        public List<StopEntity> stops = Collections.emptyList();
        public List<BusEntity> buses = Collections.emptyList();
        public List<BusRouteEntity> busRoutes = Collections.emptyList();
        public Map<String, List<RouteStopEntity>> routeStopsByRoute = Collections.emptyMap();
        public List<TripEntity> completedTrips = Collections.emptyList();
        public ZoneId zoneId = ZoneId.systemDefault();
        public int nowMinuteOfDay;
    }

    public static final class ScheduleContent {
        public final ScheduleEvidenceKind evidenceKind;
        public final String routeId;
        public final String routeTitle;
        public final Operator operator;
        public final ServiceClass serviceClass;
        public final String busLabel;
        public final int departureMinuteOfDay;
        @Nullable
        public final Integer durationMinutes;
        @Nullable
        public final Integer arrivalMinuteOfDay;
        public final int evidenceTripCount;

        private ScheduleContent(
                ScheduleEvidenceKind evidenceKind,
                String routeId,
                String routeTitle,
                Operator operator,
                ServiceClass serviceClass,
                String busLabel,
                int departureMinuteOfDay,
                @Nullable Integer durationMinutes,
                @Nullable Integer arrivalMinuteOfDay,
                int evidenceTripCount) {
            this.evidenceKind = evidenceKind;
            this.routeId = routeId;
            this.routeTitle = routeTitle;
            this.operator = operator;
            this.serviceClass = serviceClass;
            this.busLabel = busLabel;
            this.departureMinuteOfDay = departureMinuteOfDay;
            this.durationMinutes = durationMinutes;
            this.arrivalMinuteOfDay = arrivalMinuteOfDay;
            this.evidenceTripCount = evidenceTripCount;
        }
    }

    @NonNull
    public static ScheduleSectionState scheduleSectionState(boolean hasScheduleCandidate,
                                                            boolean locationReady) {
        if (hasScheduleCandidate) {
            return ScheduleSectionState.CARD;
        }
        return locationReady ? ScheduleSectionState.EMPTY : ScheduleSectionState.LOCATION_NEEDED;
    }

    public static boolean shouldShowFirstUse(@Nullable List<RouteEntity> routes) {
        return routes == null || routes.isEmpty();
    }

    /**
     * Selects the next saved bus departure that has real local schedule evidence. User-entered
     * usual departures are preferred for a bus, then locally learned patterns, then predictions.
     * Verified timetables are never assumed.
     */
    @Nullable
    public static ScheduleContent selectSchedule(@Nullable ScheduleInput input) {
        if (input == null) {
            return null;
        }
        ZoneId zone = input.zoneId != null ? input.zoneId : ZoneId.systemDefault();
        List<ScheduleEvidence.TripObservation> observations = new ArrayList<>();
        if (input.completedTrips != null) {
            for (TripEntity trip : input.completedTrips) {
                if (trip == null) {
                    continue;
                }
                observations.add(new ScheduleEvidence.TripObservation(
                        trip.routeId,
                        trip.busId,
                        trip.serviceClass,
                        trip.journeyStatus,
                        trip.getEffectiveOutcome(),
                        trip.observedOriginDepartureMillis,
                        trip.actualCompletionMillis,
                        trip.isManualEntry,
                        trip.isSyntheticDebugData));
            }
        }

        Map<String, StopEntity> stopMap = new HashMap<>();
        if (input.stops != null) {
            for (StopEntity stop : input.stops) {
                if (stop != null && stop.stopId != null) {
                    stopMap.put(stop.stopId, stop);
                }
            }
        }
        Map<String, RouteEntity> routeMap = new HashMap<>();
        if (input.routes != null) {
            for (RouteEntity route : input.routes) {
                if (route != null && route.routeId != null) {
                    routeMap.put(route.routeId, route);
                }
            }
        }
        Map<Long, BusEntity> busMap = new HashMap<>();
        if (input.buses != null) {
            for (BusEntity bus : input.buses) {
                if (bus != null) {
                    busMap.put(bus.busId, bus);
                }
            }
        }
        Map<String, List<RouteStopEntity>> routeStopsByRoute = input.routeStopsByRoute != null
                ? input.routeStopsByRoute : Collections.emptyMap();
        int nowMinute = normalizeMinute(input.nowMinuteOfDay);

        ScheduleContent best = null;
        int bestDelta = Integer.MAX_VALUE;
        int bestPriority = Integer.MAX_VALUE;
        Set<String> seenLinks = new HashSet<>();

        if (input.busRoutes != null) {
            for (BusRouteEntity link : input.busRoutes) {
                if (link == null || link.routeId == null || link.routeId.trim().isEmpty()) {
                    continue;
                }
                if (!seenLinks.add(link.routeId + "#" + link.busId)) {
                    continue;
                }
                RouteEntity route = routeMap.get(link.routeId);
                BusEntity bus = busMap.get(link.busId);
                if (route == null || bus == null) {
                    continue;
                }
                ScheduleEvidence.BusScheduleState state = ScheduleEvidence.evaluateBus(
                        route.routeId,
                        bus.busId,
                        bus.serviceClass,
                        bus.usualDepartureMinuteOfDay,
                        observations,
                        zone);
                ScheduleEvidenceKind kind;
                int departureMinute;
                if (state.userEnteredUsualDepartureMinuteOfDay != null) {
                    kind = ScheduleEvidenceKind.USUAL;
                    departureMinute = state.userEnteredUsualDepartureMinuteOfDay;
                } else if (state.learnedTypicalMinuteOfDay() != null) {
                    kind = ScheduleEvidenceKind.LEARNED;
                    departureMinute = state.learnedTypicalMinuteOfDay();
                } else if (state.predictedNextDepartureMinuteOfDay != null) {
                    kind = ScheduleEvidenceKind.PREDICTED;
                    departureMinute = state.predictedNextDepartureMinuteOfDay;
                } else {
                    continue;
                }
                departureMinute = normalizeMinute(departureMinute);
                int delta = (departureMinute - nowMinute + MINUTES_PER_DAY) % MINUTES_PER_DAY;
                int priority = kind == ScheduleEvidenceKind.USUAL ? 0
                        : kind == ScheduleEvidenceKind.LEARNED ? 1 : 2;
                boolean better = best == null
                        || delta < bestDelta
                        || (delta == bestDelta && priority < bestPriority)
                        || (delta == bestDelta && priority == bestPriority
                        && route.routeId.compareTo(best.routeId) < 0);
                if (!better) {
                    continue;
                }
                Integer durationMinutes = estimateDurationMinutes(
                        routeStopsByRoute.get(route.routeId),
                        stopMap,
                        bus.serviceClass);
                Integer arrivalMinute = durationMinutes != null
                        ? (departureMinute + durationMinutes) % MINUTES_PER_DAY
                        : null;
                best = new ScheduleContent(
                        kind,
                        route.routeId,
                        formatRouteTitle(route,
                                stopMap.get(route.originStopId),
                                stopMap.get(route.destinationStopId)),
                        bus.operator != null ? bus.operator : Operator.OTHER,
                        bus.serviceClass,
                        formatBusNumber(bus.displayName),
                        departureMinute,
                        durationMinutes,
                        arrivalMinute,
                        state.evidenceTripCount());
                bestDelta = delta;
                bestPriority = priority;
            }
        }
        return best;
    }

    @Nullable
    private static Integer estimateDurationMinutes(
            @Nullable List<RouteStopEntity> routeStops,
            @NonNull Map<String, StopEntity> stopMap,
            @Nullable ServiceClass serviceClass) {
        if (routeStops == null || routeStops.size() < 2 || serviceClass == null) {
            return null;
        }
        List<RouteStopEntity> ordered = new ArrayList<>(routeStops);
        Collections.sort(ordered, Comparator.comparingInt(item ->
                item != null ? item.sequenceOrder : Integer.MAX_VALUE));
        ServiceClassProfile profile = ServiceClassProfile.of(serviceClass);
        List<EtaPredictionEngine.RouteStopInput> inputs = new ArrayList<>(ordered.size());
        long previousOffsetSec = -1L;
        double previousDistanceKm = -1.0;
        for (RouteStopEntity routeStop : ordered) {
            if (routeStop == null) {
                return null;
            }
            StopEntity stop = stopMap.get(routeStop.stopId);
            if (stop == null) {
                return null;
            }
            long offsetSec = routeStop.mapBaselineOffsetSec;
            double distanceKm = routeStop.distanceFromOriginKm;
            if (offsetSec < 0L || offsetSec < previousOffsetSec
                    || !Double.isFinite(distanceKm) || distanceKm < 0.0
                    || distanceKm < previousDistanceKm) {
                return null;
            }
            StopType stopType = stop.stopType != null ? stop.stopType : StopType.PASSING_STOP;
            int dwellSec = profile.expectedDwellSec(
                    stopType, stop.isFareStage, stop.defaultDwellSec);
            inputs.add(new EtaPredictionEngine.RouteStopInput(
                    stop.stopId,
                    stopType,
                    stop.isFareStage,
                    dwellSec,
                    offsetSec));
            previousOffsetSec = offsetSec;
            previousDistanceKm = distanceKm;
        }
        if (previousOffsetSec <= 0L) {
            return null;
        }
        long durationSec = EtaPredictionEngine.estimateTotalBaselineDurationSec(
                serviceClass, inputs);
        if (durationSec <= 0L) {
            return null;
        }
        long minutes = Math.max(1L, Math.round(durationSec / 60.0));
        if (minutes > Integer.MAX_VALUE) {
            return null;
        }
        return (int) minutes;
    }

    @NonNull
    public static String formatMinuteOfDay(int minuteOfDay) {
        int normalized = normalizeMinute(minuteOfDay);
        int hour24 = normalized / 60;
        int minute = normalized % 60;
        int hour12 = hour24 % 12;
        if (hour12 == 0) {
            hour12 = 12;
        }
        return String.format(
                Locale.US,
                "%d:%02d %s",
                hour12,
                minute,
                hour24 < 12 ? "am" : "pm");
    }

    @NonNull
    public static String formatDurationMinutes(int minutes) {
        int safe = Math.max(0, minutes);
        int hours = safe / 60;
        int mins = safe % 60;
        if (hours > 0 && mins > 0) {
            return hours + "h " + mins + "m";
        }
        if (hours > 0) {
            return hours + "h";
        }
        return mins + "m";
    }

    @NonNull
    public static String formatRouteTitle(@NonNull RouteEntity route,
                                          @Nullable StopEntity origin,
                                          @Nullable StopEntity destination) {
        String originLabel = stopNameLabel(origin);
        String destLabel = stopNameLabel(destination);
        if (originLabel != null && destLabel != null) {
            return originLabel + " \u2192 " + destLabel;
        }
        String routeName = trimToEmpty(route.routeName);
        if (!routeName.isEmpty()) {
            return routeName;
        }
        String routeId = trimToEmpty(route.routeId);
        return routeId.isEmpty() ? "Saved route" : routeId;
    }

    @Nullable
    private static String stopNameLabel(@Nullable StopEntity stop) {
        if (stop == null) {
            return null;
        }
        String name = trimToEmpty(stop.stopName);
        if (!name.isEmpty()) {
            return name;
        }
        String code = trimToEmpty(stop.stopCode);
        return code.isEmpty() ? null : code;
    }

    @NonNull
    private static String formatBusNumber(@Nullable String displayName) {
        return trimToEmpty(displayName);
    }

    // ---------------------------------------------------------------------------------------
    // Suggested journey
    // ---------------------------------------------------------------------------------------

    public static boolean shouldShowSuggestion(boolean autoDetectionEnabled,
                                               boolean hasPendingSuggestion,
                                               boolean hasActiveTrip,
                                               boolean hasInterruptedTrip) {
        return autoDetectionEnabled
                && hasPendingSuggestion
                && !hasActiveTrip
                && !hasInterruptedTrip;
    }

    @NonNull
    public static String formatSuggestionStops(@Nullable JourneySuggestionRow row) {
        if (row == null) {
            return "";
        }
        String origin = firstNonEmpty(row.originStopName, row.originStopCode);
        String destination = firstNonEmpty(row.destinationStopName, row.destinationStopCode);
        if (origin != null && destination != null) {
            return origin + " \u2192 " + destination;
        }
        if (origin != null) {
            return origin;
        }
        if (destination != null) {
            return destination;
        }
        return trimToEmpty(row.routeName);
    }

    @NonNull
    public static String formatSuggestionTimeRange(long startMillis,
                                                   long endMillis,
                                                   @Nullable ZoneId zoneId) {
        ZoneId zone = zoneId != null ? zoneId : ZoneId.systemDefault();
        if (startMillis <= 0L && endMillis <= 0L) {
            return "";
        }
        if (startMillis <= 0L) {
            return formatDateTime(endMillis, zone, LocalDate.now(zone), Locale.getDefault());
        }
        if (endMillis <= 0L) {
            return formatDateTime(startMillis, zone, LocalDate.now(zone), Locale.getDefault());
        }
        ZonedDateTime start = Instant.ofEpochMilli(startMillis).atZone(zone);
        ZonedDateTime end = Instant.ofEpochMilli(endMillis).atZone(zone);
        if (start.toLocalDate().equals(end.toLocalDate())) {
            String prefix = datePrefix(start.toLocalDate(), LocalDate.now(zone), Locale.getDefault());
            boolean startAm = start.getHour() < 12;
            boolean endAm = end.getHour() < 12;
            if (startAm == endAm) {
                return prefix + formatClockNoPeriod(start) + " \u2013 " + formatClock(end);
            }
            return prefix + formatClock(start) + " \u2013 " + formatClock(end);
        }
        return formatDateTime(startMillis, zone, LocalDate.now(zone), Locale.getDefault())
                + " \u2013 " + formatDateTime(endMillis, zone, LocalDate.now(zone), Locale.getDefault());
    }

    private static String datePrefix(@NonNull LocalDate date,
                                     @NonNull LocalDate today,
                                     @NonNull Locale locale) {
        if (date.equals(today)) {
            return "";
        }
        return HistoryFormats.dateLabel(date, today, locale) + " \u00b7 ";
    }

    // ---------------------------------------------------------------------------------------
    // Recent journeys
    // ---------------------------------------------------------------------------------------

    public enum RecentStatusTone {
        NEUTRAL,
        POSITIVE,
        NEGATIVE
    }

    public static final class RecentJourneyContent {
        public final long tripId;
        public final String corridorLabel;
        public final String timeLabel;
        public final String statusLabel;
        public final RecentStatusTone statusTone;
        public final boolean partial;

        private RecentJourneyContent(
                long tripId,
                String corridorLabel,
                String timeLabel,
                String statusLabel,
                RecentStatusTone statusTone,
                boolean partial) {
            this.tripId = tripId;
            this.corridorLabel = corridorLabel;
            this.timeLabel = timeLabel;
            this.statusLabel = statusLabel;
            this.statusTone = statusTone;
            this.partial = partial;
        }
    }

    @Nullable
    public static RecentJourneyContent recentJourney(@Nullable TripHistoryRow row,
                                                     @Nullable ZoneId zoneId,
                                                     @Nullable LocalDate today,
                                                     @Nullable Locale locale) {
        if (row == null || row.trip == null) {
            return null;
        }
        TripEntity trip = row.trip;
        ZoneId zone = zoneId != null ? zoneId : ZoneId.systemDefault();
        LocalDate todayDate = today != null ? today : LocalDate.now(zone);
        Locale localeValue = locale != null ? locale : Locale.getDefault();

        boolean partial = trip.isPartialJourney();
        TripAnalytics analytics = TripAnalytics.from(trip, null);
        long start = analytics.startMillis;
        long end = analytics.endMillis;
        String timeLabel = formatRecentTime(start, end, zone, todayDate, localeValue);

        String statusLabel;
        RecentStatusTone tone;
        if (partial) {
            statusLabel = "Partial journey";
            tone = RecentStatusTone.NEUTRAL;
        } else {
            TripArrivalStatus status = analytics.arrival;
            switch (status.kind) {
                case ON_TIME:
                    statusLabel = "On time";
                    tone = RecentStatusTone.POSITIVE;
                    break;
                case LATE:
                    statusLabel = "Delayed by " + status.deviationMinutes + " min";
                    tone = RecentStatusTone.NEGATIVE;
                    break;
                case EARLY:
                    statusLabel = "Arrived " + status.deviationMinutes + " min early";
                    tone = RecentStatusTone.POSITIVE;
                    break;
                case UNAVAILABLE:
                default:
                    statusLabel = "Arrival status unavailable";
                    tone = RecentStatusTone.NEUTRAL;
                    break;
            }
        }
        return new RecentJourneyContent(
                trip.tripId,
                recentCorridorLabel(row),
                timeLabel,
                statusLabel,
                tone,
                partial);
    }

    @NonNull
    public static String recentCorridorLabel(@Nullable TripHistoryRow row) {
        if (row == null) {
            return "Saved route";
        }
        boolean partial = row.trip != null && row.trip.isPartialJourney();
        String origin = compactStopLabel(row.originStopCode, row.originStopName);
        String destination = partial
                ? compactStopLabel(row.alightingStopCode, row.alightingStopName)
                : compactStopLabel(row.destinationStopCode, row.destinationStopName);
        if (destination == null && partial && row.trip != null
                && row.trip.alightingStopId != null
                && !row.trip.alightingStopId.trim().isEmpty()) {
            destination = row.trip.alightingStopId.trim();
        }
        if (origin != null && destination != null) {
            return origin + " \u2192 " + destination;
        }
        if (partial && destination != null) {
            return "Ended at " + destination;
        }
        String routeName = trimToEmpty(row.routeName);
        if (!routeName.isEmpty()) {
            return routeName;
        }
        return "Saved route";
    }

    @Nullable
    private static String compactStopLabel(@Nullable String code, @Nullable String name) {
        String codeValue = trimToEmpty(code);
        if (!codeValue.isEmpty()) {
            return codeValue;
        }
        String nameValue = trimToEmpty(name);
        return nameValue.isEmpty() ? null : nameValue;
    }

    @NonNull
    private static String formatRecentTime(long startMillis,
                                           long endMillis,
                                           @NonNull ZoneId zone,
                                           @NonNull LocalDate today,
                                           @NonNull Locale locale) {
        if (startMillis <= 0L && endMillis <= 0L) {
            return "-";
        }
        if (startMillis <= 0L) {
            return formatDateTime(endMillis, zone, today, locale);
        }
        if (endMillis <= 0L) {
            return formatDateTime(startMillis, zone, today, locale);
        }
        ZonedDateTime start = Instant.ofEpochMilli(startMillis).atZone(zone);
        ZonedDateTime end = Instant.ofEpochMilli(endMillis).atZone(zone);
        if (start.toLocalDate().equals(end.toLocalDate())) {
            return HistoryFormats.dateLabel(start.toLocalDate(), today, locale)
                    + " \u00b7 " + formatClock(start) + " \u2013 " + formatClock(end);
        }
        return formatDateTime(startMillis, zone, today, locale)
                + " \u2013 " + formatDateTime(endMillis, zone, today, locale);
    }

    @NonNull
    private static String formatDateTime(long millis,
                                         @NonNull ZoneId zone,
                                         @NonNull LocalDate today,
                                         @NonNull Locale locale) {
        if (millis <= 0L) {
            return "-";
        }
        ZonedDateTime dateTime = Instant.ofEpochMilli(millis).atZone(zone);
        return HistoryFormats.dateLabel(dateTime.toLocalDate(), today, locale)
                + " \u00b7 " + formatClock(dateTime);
    }

    @NonNull
    private static String formatClock(@NonNull ZonedDateTime dateTime) {
        int hour = dateTime.getHour();
        int hour12 = hour % 12;
        if (hour12 == 0) {
            hour12 = 12;
        }
        return String.format(
                Locale.US,
                "%d:%02d %s",
                hour12,
                dateTime.getMinute(),
                hour < 12 ? "am" : "pm");
    }

    @NonNull
    private static String formatClockNoPeriod(@NonNull ZonedDateTime dateTime) {
        int hour = dateTime.getHour();
        int hour12 = hour % 12;
        if (hour12 == 0) {
            hour12 = 12;
        }
        return String.format(Locale.US, "%d:%02d", hour12, dateTime.getMinute());
    }

    // ---------------------------------------------------------------------------------------
    // Shared helpers
    // ---------------------------------------------------------------------------------------

    private static int normalizeMinute(int minuteOfDay) {
        return ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY;
    }

    @Nullable
    private static String firstNonEmpty(@Nullable String first, @Nullable String second) {
        String one = trimToEmpty(first);
        if (!one.isEmpty()) {
            return one;
        }
        String two = trimToEmpty(second);
        return two.isEmpty() ? null : two;
    }

    @NonNull
    private static String trimToEmpty(@Nullable String value) {
        return value == null ? "" : value.trim();
    }
}
