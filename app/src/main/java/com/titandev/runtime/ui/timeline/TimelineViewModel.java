package com.titandev.runtime.ui.timeline;

import android.app.Application;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.domain.EtaPredictionEngine;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.HistoricalObservationValidator;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;
import com.titandev.runtime.domain.TrackingQuality;
import com.titandev.runtime.domain.TripState;
import com.titandev.runtime.tracking.LiveTrackingService;
import com.titandev.runtime.tracking.TrackingSessionStore;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * ViewModel for {@link TimelineActivity}.
 * Loads corridor stops, computes cold-start-safe baseline ETAs via {@link EtaPredictionEngine},
 * and exposes {@link #updateLiveSnapshot} for Phase 2D's {@code LiveTrackingService}.
 */
public class TimelineViewModel extends AndroidViewModel {

    private static final String TAG = "TimelineViewModel";
    private static final int HISTORY_TRIP_LIMIT = 40;

    public enum NodeStatus {
        PASSED,
        CURRENT,
        UPCOMING
    }

    public static final class TimelineStopItem {
        public final StopEntity stop;
        public final RouteStopEntity routeStop;
        public final EtaPredictionEngine.StopEtaPrediction prediction;
        public final NodeStatus nodeStatus;
        public final HaltReason haltReason;
        /**
         * Latest accepted live per-stop snapshot for an active/finalized tracking session,
         * or {@code null} for the idle route preview (which uses the prediction engine only).
         */
        @Nullable
        public final TrackingSessionStore.LiveStopSnapshot liveStop;

        public TimelineStopItem(
                StopEntity stop,
                RouteStopEntity routeStop,
                EtaPredictionEngine.StopEtaPrediction prediction,
                NodeStatus nodeStatus,
                HaltReason haltReason) {
            this(stop, routeStop, prediction, nodeStatus, haltReason, null);
        }

        public TimelineStopItem(
                StopEntity stop,
                RouteStopEntity routeStop,
                EtaPredictionEngine.StopEtaPrediction prediction,
                NodeStatus nodeStatus,
                HaltReason haltReason,
                @Nullable TrackingSessionStore.LiveStopSnapshot liveStop) {
            this.stop = stop;
            this.routeStop = routeStop;
            this.prediction = prediction;
            this.nodeStatus = nodeStatus;
            this.haltReason = haltReason;
            this.liveStop = liveStop;
        }

        /**
         * Reach time rendered in the live ETA column: the service's per-stop projection/observed
         * time when a live snapshot exists, otherwise the idle preview prediction.
         */
        public long displayReachMillis() {
            if (liveStop != null) {
                return liveStop.liveReachMillis;
            }
            return prediction != null ? prediction.avgReachMillis : 0L;
        }

        public long displayLeaveMillis() {
            if (liveStop != null) {
                return liveStop.liveLeaveMillis;
            }
            return prediction != null ? prediction.avgLeaveMillis : 0L;
        }
    }

    public static final class TimelineUiState {
        public final String headerTitle;
        public final ServiceClass serviceClass;
        public final Operator operator;
        public final String busLabel;
        public final List<TimelineStopItem> stops;
        public final boolean isTracking;
        public final boolean isPaused;
        public final TripState liveState;
        public final double speedKmh;
        public final long movingSec;
        public final long dwellSec;
        public final long trafficSec;
        public final int currentStopIndex;
        public final long accumulatedDelaySec;
        @NonNull
        public final JourneyStatus journeyStatus;
        public final boolean isVerifying;
        @NonNull
        public final String noticeMessage;
        public final long noticeTimestampMillis;
        public final boolean canConfirmDeparture;
        public final long journeyAnchorMillis;

        // Extended live snapshot fields (Fix 6).
        @NonNull
        public final TrackingQuality trackingQuality;
        public final boolean arrivalConfirmationPending;
        public final long unexpectedHaltSec;
        public final long slowCongestionSec;
        public final double distanceToNextStopMeters;
        public final double remainingDistanceMeters;
        public final double progressFraction;
        @NonNull
        public final HaltReason activeHaltReason;
        public final boolean simulated;
        @NonNull
        public final String routeIssueMessage;
        public final boolean stopConfirmationPending;
        public final boolean stopConfirmationAlightingCandidate;
        @Nullable
        public final String pendingAlightStopId;
        @Nullable
        public final String pendingAlightStopName;

        // UI-02 live-state fields mapped honestly from the tracking snapshot.
        public final boolean gpsAvailable;
        public final double gpsAccuracyMeters;
        public final boolean simulationFeedActive;
        public final long currentHaltDurationSec;
        public final boolean stationaryWarningActive;
        public final boolean offRoute;
        public final double bearingDegrees;
        @Nullable
        public final String currentStopId;
        @Nullable
        public final String nextStopId;
        public final long tripId;
        public final double distanceAlongRouteKm;
        public final double distanceTravelledMeters;
        public final double distanceKm;
        public final double topSpeedKmh;
        public final double currentLatitude;
        public final double currentLongitude;
        public final long currentLocationTimestampMillis;
        public final long snapshotTimestampMillis;

        public TimelineUiState(
                String headerTitle,
                ServiceClass serviceClass,
                Operator operator,
                String busLabel,
                List<TimelineStopItem> stops,
                boolean isTracking,
                boolean isPaused,
                TripState liveState,
                double speedKmh,
                long movingSec,
                long dwellSec,
                long trafficSec,
                int currentStopIndex,
                long accumulatedDelaySec,
                @NonNull JourneyStatus journeyStatus,
                boolean isVerifying,
                @NonNull String noticeMessage,
                long noticeTimestampMillis,
                boolean canConfirmDeparture,
                long journeyAnchorMillis,
                @NonNull TrackingQuality trackingQuality,
                boolean arrivalConfirmationPending,
                long unexpectedHaltSec,
                long slowCongestionSec,
                double distanceToNextStopMeters,
                double remainingDistanceMeters,
                double progressFraction,
                @NonNull HaltReason activeHaltReason,
                boolean simulated,
                @NonNull String routeIssueMessage,
                boolean stopConfirmationPending,
                boolean stopConfirmationAlightingCandidate,
                @Nullable String pendingAlightStopId,
                @Nullable String pendingAlightStopName) {
            this(headerTitle, serviceClass, operator, busLabel, stops, isTracking, isPaused,
                    liveState, speedKmh, movingSec, dwellSec, trafficSec, currentStopIndex,
                    accumulatedDelaySec, journeyStatus, isVerifying, noticeMessage,
                    noticeTimestampMillis, canConfirmDeparture, journeyAnchorMillis,
                    trackingQuality, arrivalConfirmationPending, unexpectedHaltSec,
                    slowCongestionSec, distanceToNextStopMeters, remainingDistanceMeters,
                    progressFraction, activeHaltReason, simulated, routeIssueMessage,
                    stopConfirmationPending, stopConfirmationAlightingCandidate,
                    pendingAlightStopId, pendingAlightStopName,
                    true, Double.NaN, false, 0L, false, false, Double.NaN,
                    null, null, 0L, 0.0, 0.0, 0.0, 0.0);
        }

        public TimelineUiState(
                String headerTitle,
                ServiceClass serviceClass,
                Operator operator,
                String busLabel,
                List<TimelineStopItem> stops,
                boolean isTracking,
                boolean isPaused,
                TripState liveState,
                double speedKmh,
                long movingSec,
                long dwellSec,
                long trafficSec,
                int currentStopIndex,
                long accumulatedDelaySec,
                @NonNull JourneyStatus journeyStatus,
                boolean isVerifying,
                @NonNull String noticeMessage,
                long noticeTimestampMillis,
                boolean canConfirmDeparture,
                long journeyAnchorMillis,
                @NonNull TrackingQuality trackingQuality,
                boolean arrivalConfirmationPending,
                long unexpectedHaltSec,
                long slowCongestionSec,
                double distanceToNextStopMeters,
                double remainingDistanceMeters,
                double progressFraction,
                @NonNull HaltReason activeHaltReason,
                boolean simulated,
                @NonNull String routeIssueMessage,
                boolean stopConfirmationPending,
                boolean stopConfirmationAlightingCandidate,
                @Nullable String pendingAlightStopId,
                @Nullable String pendingAlightStopName,
                boolean gpsAvailable,
                double gpsAccuracyMeters,
                boolean simulationFeedActive,
                long currentHaltDurationSec,
                boolean stationaryWarningActive,
                boolean offRoute,
                double bearingDegrees,
                @Nullable String currentStopId,
                @Nullable String nextStopId,
                long tripId,
                double distanceAlongRouteKm,
                double distanceTravelledMeters,
                double distanceKm,
                double topSpeedKmh) {
            this(headerTitle, serviceClass, operator, busLabel, stops, isTracking, isPaused,
                    liveState, speedKmh, movingSec, dwellSec, trafficSec, currentStopIndex,
                    accumulatedDelaySec, journeyStatus, isVerifying, noticeMessage,
                    noticeTimestampMillis, canConfirmDeparture, journeyAnchorMillis,
                    trackingQuality, arrivalConfirmationPending, unexpectedHaltSec,
                    slowCongestionSec, distanceToNextStopMeters, remainingDistanceMeters,
                    progressFraction, activeHaltReason, simulated, routeIssueMessage,
                    stopConfirmationPending, stopConfirmationAlightingCandidate,
                    pendingAlightStopId, pendingAlightStopName,
                    gpsAvailable, gpsAccuracyMeters, simulationFeedActive,
                    currentHaltDurationSec, stationaryWarningActive, offRoute,
                    bearingDegrees, currentStopId, nextStopId, tripId,
                    distanceAlongRouteKm, distanceTravelledMeters, distanceKm, topSpeedKmh,
                    Double.NaN, Double.NaN, 0L, 0L);
        }

        public TimelineUiState(
                String headerTitle,
                ServiceClass serviceClass,
                Operator operator,
                String busLabel,
                List<TimelineStopItem> stops,
                boolean isTracking,
                boolean isPaused,
                TripState liveState,
                double speedKmh,
                long movingSec,
                long dwellSec,
                long trafficSec,
                int currentStopIndex,
                long accumulatedDelaySec,
                @NonNull JourneyStatus journeyStatus,
                boolean isVerifying,
                @NonNull String noticeMessage,
                long noticeTimestampMillis,
                boolean canConfirmDeparture,
                long journeyAnchorMillis,
                @NonNull TrackingQuality trackingQuality,
                boolean arrivalConfirmationPending,
                long unexpectedHaltSec,
                long slowCongestionSec,
                double distanceToNextStopMeters,
                double remainingDistanceMeters,
                double progressFraction,
                @NonNull HaltReason activeHaltReason,
                boolean simulated,
                @NonNull String routeIssueMessage,
                boolean stopConfirmationPending,
                boolean stopConfirmationAlightingCandidate,
                @Nullable String pendingAlightStopId,
                @Nullable String pendingAlightStopName,
                boolean gpsAvailable,
                double gpsAccuracyMeters,
                boolean simulationFeedActive,
                long currentHaltDurationSec,
                boolean stationaryWarningActive,
                boolean offRoute,
                double bearingDegrees,
                @Nullable String currentStopId,
                @Nullable String nextStopId,
                long tripId,
                double distanceAlongRouteKm,
                double distanceTravelledMeters,
                double distanceKm,
                double topSpeedKmh,
                double currentLatitude,
                double currentLongitude,
                long currentLocationTimestampMillis,
                long snapshotTimestampMillis) {
            this.headerTitle = headerTitle;
            this.serviceClass = serviceClass;
            this.operator = operator;
            this.busLabel = busLabel;
            this.stops = stops;
            this.isTracking = isTracking;
            this.isPaused = isPaused;
            this.liveState = liveState;
            this.speedKmh = speedKmh;
            this.movingSec = movingSec;
            this.dwellSec = dwellSec;
            this.trafficSec = trafficSec;
            this.currentStopIndex = currentStopIndex;
            this.accumulatedDelaySec = accumulatedDelaySec;
            this.journeyStatus = journeyStatus;
            this.isVerifying = isVerifying;
            this.noticeMessage = noticeMessage;
            this.noticeTimestampMillis = noticeTimestampMillis;
            this.canConfirmDeparture = canConfirmDeparture;
            this.journeyAnchorMillis = journeyAnchorMillis;
            this.trackingQuality = trackingQuality;
            this.arrivalConfirmationPending = arrivalConfirmationPending;
            this.unexpectedHaltSec = unexpectedHaltSec;
            this.slowCongestionSec = slowCongestionSec;
            this.distanceToNextStopMeters = distanceToNextStopMeters;
            this.remainingDistanceMeters = remainingDistanceMeters;
            this.progressFraction = progressFraction;
            this.activeHaltReason = activeHaltReason;
            this.simulated = simulated;
            this.routeIssueMessage = routeIssueMessage;
            this.stopConfirmationPending = stopConfirmationPending;
            this.stopConfirmationAlightingCandidate = stopConfirmationAlightingCandidate;
            this.pendingAlightStopId = pendingAlightStopId;
            this.pendingAlightStopName = pendingAlightStopName;
            this.gpsAvailable = gpsAvailable;
            this.gpsAccuracyMeters = gpsAccuracyMeters;
            this.simulationFeedActive = simulationFeedActive;
            this.currentHaltDurationSec = currentHaltDurationSec;
            this.stationaryWarningActive = stationaryWarningActive;
            this.offRoute = offRoute;
            this.bearingDegrees = bearingDegrees;
            this.currentStopId = currentStopId;
            this.nextStopId = nextStopId;
            this.tripId = tripId;
            this.distanceAlongRouteKm = distanceAlongRouteKm;
            this.distanceTravelledMeters = distanceTravelledMeters;
            this.distanceKm = distanceKm;
            this.topSpeedKmh = topSpeedKmh;
            this.currentLatitude = currentLatitude;
            this.currentLongitude = currentLongitude;
            this.currentLocationTimestampMillis = currentLocationTimestampMillis;
            this.snapshotTimestampMillis = snapshotTimestampMillis;
        }
    }

    private final AppDatabase db;
    private final AppExecutors executors;
    private final Observer<TrackingSessionStore.LiveSnapshot> snapshotObserver;
    private final MutableLiveData<TimelineUiState> uiState = new MutableLiveData<>();

    @Nullable
    private RouteEntity loadedRoute;
    private final List<StopEntity> orderedStops = new ArrayList<>();
    private final List<RouteStopEntity> orderedRouteStops = new ArrayList<>();
    private final List<EtaPredictionEngine.HistoricalStopSample> historicalSamples = new ArrayList<>();
    private final List<TrackingSessionStore.LiveStopSnapshot> liveStopSnapshots = new ArrayList<>();
    private final List<BusEntity> availableBuses = new ArrayList<>();
    private int routeLoadGeneration = 0;
    private int selectedBusIndex = -1;

    private ServiceClass serviceClass = ServiceClass.ORD;
    private Operator operator = Operator.KSRTC;
    @Nullable
    private Long selectedBusId;
    private String busLabel = "";
    private long tripStartMillis = 0L;
    /**
     * Immutable baseline anchor captured from the trip's initial request time. Baseline column
     * times are always computed from this anchor, never from live departure or current time.
     */
    private long baselineAnchorMillis = 0L;

    private boolean isTracking = false;
    private boolean isVerifying = false;
    private boolean isPaused = false;
    private TripState liveState = TripState.WAITING;
    private JourneyStatus journeyStatus = JourneyStatus.CANCELLED;
    private String noticeMessage = "";
    private long noticeTimestampMillis = 0L;
    private double speedKmh = 0.0;
    private int currentStopIndex = -1;
    private long accumulatedDelaySec = 0L;
    private long movingSec = 0L;
    private long dwellSec = 0L;
    private long trafficSec = 0L;
    private TrackingQuality trackingQuality = TrackingQuality.OK;
    private boolean arrivalConfirmationPending = false;
    private long unexpectedHaltSec = 0L;
    private long slowCongestionSec = 0L;
    private double distanceToNextStopMeters = Double.NaN;
    private double remainingDistanceMeters = 0.0;
    private double progressFraction = 0.0;
    @NonNull
    private HaltReason activeHaltReason = HaltReason.NONE;
    private boolean simulated = false;
    @NonNull
    private String routeIssueMessage = "";
    private boolean stopConfirmationPending = false;
    private boolean stopConfirmationAlightingCandidate = false;
    @Nullable
    private String pendingAlightStopId;
    @Nullable
    private String pendingAlightStopName;
    private boolean gpsAvailable = true;
    private double gpsAccuracyMeters = Double.NaN;
    private boolean simulationFeedActive = false;
    private long currentHaltDurationSec = 0L;
    private boolean stationaryWarningActive = false;
    private boolean offRoute = false;
    private double bearingDegrees = Double.NaN;
    @Nullable
    private String currentStopId;
    @Nullable
    private String nextStopId;
    private long tripId = 0L;
    private double distanceAlongRouteKm = 0.0;
    private double distanceTravelledMeters = 0.0;
    private double distanceKm = 0.0;
    private double topSpeedKmh = 0.0;
    private double currentLatitude = Double.NaN;
    private double currentLongitude = Double.NaN;
    private long currentLocationTimestampMillis = 0L;
    private long snapshotTimestampMillis = 0L;

    public TimelineViewModel(@NonNull Application application) {
        super(application);
        if (application instanceof RunTimeApplication) {
            RunTimeApplication app = (RunTimeApplication) application;
            this.db = app.getDatabase();
            this.executors = app.getExecutors();
        } else {
            this.db = AppDatabase.getInstance(application);
            this.executors = new AppExecutors();
        }
        this.snapshotObserver = this::onLiveSnapshot;
        TrackingSessionStore.getLiveSnapshot().observeForever(snapshotObserver);
    }

    public LiveData<TimelineUiState> getUiState() {
        return uiState;
    }

    public void loadRoute(@Nullable String routeId) {
        loadRoute(routeId, null, null, null);
    }

    /**
     * Loads a saved route and optionally preselects a real linked bus / service class / operator
     * handed off from Search Results. Selection never starts tracking and never fabricates a
     * bus: if the preferred bus is not linked to this route, a real linked bus is used instead.
     */
    public void loadRoute(@Nullable String routeId,
                          @Nullable Long preferredBusId,
                          @Nullable ServiceClass preferredServiceClass,
                          @Nullable Operator preferredOperator) {
        if (routeId == null || routeId.trim().isEmpty()) {
            publishState();
            return;
        }
        final String targetRouteId = routeId;
        final Long targetBusId = preferredBusId;
        final ServiceClass targetServiceClass = preferredServiceClass;
        final Operator targetOperator = preferredOperator;
        final int generation = ++routeLoadGeneration;
        executors.diskIO().execute(() -> {
            RouteEntity route = db.routeDao().getRouteByIdSync(targetRouteId);
            List<RouteStopEntity> routeStops = db.routeDao().getRouteStopsSync(targetRouteId);
            List<StopEntity> stops = new ArrayList<>();
            if (routeStops != null) {
                for (RouteStopEntity rs : routeStops) {
                    StopEntity s = db.stopDao().getByIdSync(rs.stopId);
                    if (s != null) {
                        stops.add(s);
                    }
                }
            }
            List<EtaPredictionEngine.HistoricalStopSample> samplesForRoute =
                    loadHistoricalSamples(targetRouteId);
            List<BusEntity> routeBuses = new ArrayList<>();
            List<BusEntity> linkedBuses = db.busDao().getBusesByRouteSync(targetRouteId);
            if (linkedBuses != null) {
                for (BusEntity bus : linkedBuses) {
                    if (bus != null) {
                        routeBuses.add(bus);
                    }
                }
            }
            final List<BusEntity> busesForRoute = routeBuses;
            final int missingStopCount = routeStops != null
                    ? Math.max(0, routeStops.size() - stops.size()) : 0;
            final boolean hadRouteStops = routeStops != null && !routeStops.isEmpty();
            executors.mainThread().execute(() -> {
                if (generation != routeLoadGeneration) {
                    return;
                }
                synchronized (TimelineViewModel.this) {
                    loadedRoute = route;
                    orderedRouteStops.clear();
                    if (routeStops != null) {
                        orderedRouteStops.addAll(routeStops);
                    }
                    orderedStops.clear();
                    orderedStops.addAll(stops);
                    if (route == null) {
                        routeIssueMessage = getApplication().getString(R.string.timeline_route_missing);
                    } else if (missingStopCount > 0) {
                        routeIssueMessage = getApplication().getString(
                                R.string.timeline_route_missing_stops_fmt, missingStopCount);
                    } else if (stops.isEmpty() || !hadRouteStops) {
                        routeIssueMessage = getApplication().getString(R.string.timeline_no_stops_for_route);
                    } else {
                        routeIssueMessage = "";
                    }
                    historicalSamples.clear();
                    historicalSamples.addAll(samplesForRoute);
                    availableBuses.clear();
                    availableBuses.addAll(busesForRoute);
                    selectedBusIndex = resolveInitialBusIndex(
                            availableBuses, targetBusId, targetServiceClass, targetOperator);
                    applySelectedBusLocked();

                    // If a live tracking session is already running for this corridor,
                    // re-attach to its latest snapshot after Activity recreation.
                    if (!isTracking && !isVerifying) {
                        TrackingSessionStore.LiveSnapshot current =
                                TrackingSessionStore.getCurrentSnapshot();
                        if (isReattachableSnapshot(current, routeId)
                                && route != null
                                && route.routeId.equals(current.routeId)) {
                            applySnapshotLocked(current);
                        } else {
                            resetIdlePreviewLocked();
                        }
                    }
                }
                publishState();
            });
        });
    }

    private static int resolveInitialBusIndex(
            @NonNull List<BusEntity> buses,
            @Nullable Long preferredBusId,
            @Nullable ServiceClass preferredServiceClass,
            @Nullable Operator preferredOperator) {
        if (buses.isEmpty()) {
            return -1;
        }
        if (preferredBusId != null) {
            for (int i = 0; i < buses.size(); i++) {
                BusEntity bus = buses.get(i);
                if (bus != null && bus.busId == preferredBusId) {
                    return i;
                }
            }
        }
        if (preferredServiceClass != null || preferredOperator != null) {
            for (int i = 0; i < buses.size(); i++) {
                BusEntity bus = buses.get(i);
                if (bus == null) {
                    continue;
                }
                boolean classOk = preferredServiceClass == null
                        || bus.serviceClass == preferredServiceClass;
                boolean operatorOk = preferredOperator == null
                        || bus.operator == preferredOperator;
                if (classOk && operatorOk) {
                    return i;
                }
            }
        }
        return 0;
    }

    private void resetIdlePreviewLocked() {
        isTracking = false;
        isVerifying = false;
        isPaused = false;
        journeyStatus = JourneyStatus.CANCELLED;
        liveState = TripState.WAITING;
        tripStartMillis = 0L;
        baselineAnchorMillis = 0L;
        currentStopIndex = -1;
        speedKmh = 0.0;
        accumulatedDelaySec = 0L;
        movingSec = 0L;
        dwellSec = 0L;
        trafficSec = 0L;
        trackingQuality = TrackingQuality.OK;
        arrivalConfirmationPending = false;
        unexpectedHaltSec = 0L;
        slowCongestionSec = 0L;
        distanceToNextStopMeters = Double.NaN;
        remainingDistanceMeters = 0.0;
        progressFraction = 0.0;
        activeHaltReason = HaltReason.NONE;
        simulated = false;
        noticeMessage = "";
        noticeTimestampMillis = 0L;
        stopConfirmationPending = false;
        stopConfirmationAlightingCandidate = false;
        pendingAlightStopId = null;
        pendingAlightStopName = null;
        gpsAvailable = true;
        gpsAccuracyMeters = Double.NaN;
        simulationFeedActive = false;
        currentHaltDurationSec = 0L;
        stationaryWarningActive = false;
        offRoute = false;
        bearingDegrees = Double.NaN;
        currentStopId = null;
        nextStopId = null;
        tripId = 0L;
        distanceAlongRouteKm = 0.0;
        distanceTravelledMeters = 0.0;
        distanceKm = 0.0;
        topSpeedKmh = 0.0;
        currentLatitude = Double.NaN;
        currentLongitude = Double.NaN;
        currentLocationTimestampMillis = 0L;
        snapshotTimestampMillis = 0L;
        liveStopSnapshots.clear();
    }

    @NonNull
    private List<EtaPredictionEngine.HistoricalStopSample> loadHistoricalSamples(@NonNull String routeId) {
        List<EtaPredictionEngine.HistoricalStopSample> samples = new ArrayList<>();
        try {
            List<TripEntity> trips = db.tripDao()
                    .getCompletedTripsByRouteSync(routeId, HISTORY_TRIP_LIMIT);
            if (trips == null) {
                return samples;
            }
            for (TripEntity trip : trips) {
                if (trip == null || trip.serviceClass == null
                        || trip.isManualEntry || trip.isSyntheticDebugData
                        || trip.isPartialJourney()) {
                    continue;
                }
                long departureReferenceMillis = trip.getOriginDepartureReferenceMillis();
                long completionMillis = trip.getCompletionTimeMillis();
                if (departureReferenceMillis <= 0L || completionMillis <= departureReferenceMillis) {
                    continue;
                }
                LocalDateTime departure = Instant.ofEpochMilli(departureReferenceMillis)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDateTime();
                int dayOfWeek = (trip.dayOfWeek >= 1 && trip.dayOfWeek <= 7)
                        ? trip.dayOfWeek
                        : departure.getDayOfWeek().getValue();
                int departureMinute = departure.getHour() * 60 + departure.getMinute();

                List<StopTimeLogEntity> logs = db.stopTimeLogDao().getLogsForTripSync(trip.tripId);
                if (logs == null) {
                    continue;
                }
                for (StopTimeLogEntity log : logs) {
                    if (log == null) {
                        continue;
                    }
                    // Inferred or manually sourced timings are estimates, never observed evidence.
                    if (log.isPassageInferred
                            || log.isManuallyEdited
                            || "INFERRED_PASSAGE".equalsIgnoreCase(log.timingSource)
                            || "MANUAL".equalsIgnoreCase(log.timingSource)) {
                        continue;
                    }
                    EtaPredictionEngine.HistoricalStopSample sample =
                            HistoricalObservationValidator.toSample(
                                    log.stopId,
                                    departureReferenceMillis,
                                    completionMillis,
                                    log.actualReachMillis,
                                    log.actualLeaveMillis,
                                    trip.serviceClass,
                                    dayOfWeek,
                                    departureMinute,
                                    log.isManuallyEdited,
                                    log.isPassageInferred);
                    if (sample != null) {
                        samples.add(sample);
                    }
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to load completed trip history for ETA", e);
            return new ArrayList<>();
        }
        return samples;
    }

    public void cycleServiceClass() {
        synchronized (this) {
            if (isTracking || isVerifying) {
                return;
            }
            ServiceClass[] values = ServiceClass.values();
            serviceClass = values[(serviceClass.ordinal() + 1) % values.length];
        }
        publishState();
    }

    public void cycleOperator() {
        synchronized (this) {
            if (isTracking || isVerifying) {
                return;
            }
            Operator[] values = Operator.values();
            operator = values[(operator.ordinal() + 1) % values.length];
        }
        publishState();
    }

    public void cycleBus() {
        synchronized (this) {
            if (isTracking || isVerifying || availableBuses.isEmpty()) {
                return;
            }
            selectedBusIndex = (selectedBusIndex + 1) % availableBuses.size();
            applySelectedBusLocked();
        }
        publishState();
    }

    private void applySelectedBusLocked() {
        if (selectedBusIndex < 0 || selectedBusIndex >= availableBuses.size()) {
            selectedBusId = null;
            busLabel = "";
            return;
        }
        BusEntity bus = availableBuses.get(selectedBusIndex);
        selectedBusId = bus.busId;
        String name = bus.displayName != null ? bus.displayName.trim() : "";
        String fleet = bus.fleetOrRegNumber != null ? bus.fleetOrRegNumber.trim() : "";
        if (!name.isEmpty()) {
            if (!fleet.isEmpty() && !name.contains(fleet)) {
                busLabel = name + " \u00b7 " + fleet;
            } else {
                busLabel = name;
            }
        } else {
            busLabel = fleet;
        }
        if (bus.operator != null) {
            operator = bus.operator;
        }
        if (bus.serviceClass != null) {
            serviceClass = bus.serviceClass;
        }
    }

    public boolean canStartLiveTrip() {
        synchronized (this) {
            return loadedRoute != null
                    && !orderedStops.isEmpty()
                    && !orderedRouteStops.isEmpty()
                    && routeIssueMessage.isEmpty();
        }
    }

    @Nullable
    public String getRouteId() {
        synchronized (this) {
            return loadedRoute != null ? loadedRoute.routeId : null;
        }
    }

    public ServiceClass getServiceClass() {
        synchronized (this) {
            return serviceClass;
        }
    }

    public Operator getOperator() {
        synchronized (this) {
            return operator;
        }
    }

    @Nullable
    public Long getBusId() {
        synchronized (this) {
            return selectedBusId;
        }
    }

    /**
     * Marks the trip request as pending verification before TimelineActivity launches
     * {@link LiveTrackingService}. No tracking, movement, timer or departure state is assumed
     * until the service confirms a fresh fix at the route origin or a recognised stop.
     */
    public boolean startLiveTrip() {
        synchronized (this) {
            if (loadedRoute == null
                    || orderedStops.isEmpty()
                    || orderedRouteStops.isEmpty()
                    || !routeIssueMessage.isEmpty()) {
                return false;
            }
            if (isTracking || isVerifying) {
                return false;
            }
            isTracking = false;
            isVerifying = true;
            isPaused = false;
            journeyStatus = JourneyStatus.PENDING_LOCATION_VERIFICATION;
            liveState = TripState.WAITING;
            tripStartMillis = 0L;
            currentStopIndex = -1;
            accumulatedDelaySec = 0L;
            movingSec = 0L;
            dwellSec = 0L;
            trafficSec = 0L;
            trackingQuality = TrackingQuality.OK;
            arrivalConfirmationPending = false;
            unexpectedHaltSec = 0L;
            slowCongestionSec = 0L;
            distanceToNextStopMeters = Double.NaN;
            remainingDistanceMeters = 0.0;
            progressFraction = 0.0;
            activeHaltReason = HaltReason.NONE;
            simulated = false;
            speedKmh = 0.0;
            noticeMessage = "";
            noticeTimestampMillis = 0L;
            stopConfirmationPending = false;
            stopConfirmationAlightingCandidate = false;
            pendingAlightStopId = null;
            pendingAlightStopName = null;
            gpsAvailable = true;
            gpsAccuracyMeters = Double.NaN;
            simulationFeedActive = false;
            currentHaltDurationSec = 0L;
            stationaryWarningActive = false;
            offRoute = false;
            bearingDegrees = Double.NaN;
            currentStopId = null;
            nextStopId = null;
            tripId = 0L;
            distanceAlongRouteKm = 0.0;
            distanceTravelledMeters = 0.0;
            distanceKm = 0.0;
            topSpeedKmh = 0.0;
            liveStopSnapshots.clear();
        }
        publishState();
        return true;
    }

    public void pauseOrResumeTrip() {
        boolean targetPaused;
        synchronized (this) {
            if (!isTracking || (journeyStatus != JourneyStatus.ACTIVE
                    && journeyStatus != JourneyStatus.PAUSED)) {
                return;
            }
            targetPaused = !isPaused;
            isPaused = targetPaused;
        }
        publishState();
        try {
            Application app = getApplication();
            app.startService(LiveTrackingService.buildPauseResumeIntent(app, targetPaused));
        } catch (RuntimeException ignored) {
            // Service unavailable; keep local UI state consistent.
        }
    }

    public void confirmDeparture() {
        synchronized (this) {
            if (!isVerifying || (journeyStatus != JourneyStatus.WAITING_AT_ORIGIN
                    && journeyStatus != JourneyStatus.WAITING_FOR_DEPARTURE)) {
                return;
            }
        }
        try {
            Application app = getApplication();
            app.startService(LiveTrackingService.buildConfirmDepartureIntent(app));
        } catch (RuntimeException ignored) {
            // Manual confirmation remains available for another tap if the service is unreachable.
        }
    }

    /**
     * Explicit user confirmation for a pending destination arrival. Completes the trip only
     * after the service accepts the confirmation.
     */
    public void confirmArrival() {
        synchronized (this) {
            if (!isTracking || !arrivalConfirmationPending) {
                return;
            }
        }
        try {
            Application app = getApplication();
            app.startService(LiveTrackingService.buildConfirmArrivalIntent(app));
        } catch (RuntimeException ignored) {
            // Manual confirmation remains available for another tap if the service is unreachable.
        }
    }

    public void stopLiveTrip() {
        String routeId;
        synchronized (this) {
            if (!isTracking && !isVerifying) {
                return;
            }
            routeId = loadedRoute != null ? loadedRoute.routeId : null;
        }
        if (routeId != null) {
            try {
                Application app = getApplication();
                app.startService(LiveTrackingService.buildStopIntent(app, routeId));
                // LiveTrackingService finalizes totals and publishes the final snapshot.
                return;
            } catch (RuntimeException ignored) {
                // Fall through to local stop if the service cannot be reached.
            }
        }
        synchronized (this) {
            resetIdlePreviewLocked();
        }
        publishState();
    }

    public void confirmAlight(@NonNull String stopId) {
        synchronized (this) {
            if (!stopConfirmationPending || !stopConfirmationAlightingCandidate
                    || pendingAlightStopId == null
                    || !pendingAlightStopId.equals(stopId)) {
                return;
            }
        }
        try {
            Application app = getApplication();
            app.startService(LiveTrackingService.buildConfirmAlightIntent(app, stopId));
        } catch (RuntimeException ignored) {
            // Service remains available for another attempt while the dialog stays pending.
        }
    }

    public void stopWithoutAlighting() {
        synchronized (this) {
            if (!stopConfirmationPending) {
                return;
            }
        }
        try {
            Application app = getApplication();
            app.startService(LiveTrackingService.buildStopWithoutAlightingIntent(app));
        } catch (RuntimeException ignored) {
            // Service remains unavailable; the session is left unchanged.
        }
    }

    public void keepTracking() {
        synchronized (this) {
            if (!stopConfirmationPending) {
                return;
            }
        }
        try {
            Application app = getApplication();
            app.startService(LiveTrackingService.buildKeepTrackingIntent(app));
        } catch (RuntimeException ignored) {
            // Service remains unavailable; the session is left unchanged.
        }
    }

    private void onLiveSnapshot(@Nullable TrackingSessionStore.LiveSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        boolean changed = false;
        synchronized (this) {
            if (loadedRoute == null || !loadedRoute.routeId.equals(snapshot.routeId)) {
                return;
            }
            JourneyStatus snapshotStatus = snapshot.journeyStatus != null
                    ? snapshot.journeyStatus : JourneyStatus.INTERRUPTED;
            if (snapshot.finalized) {
                if (!isTracking && !isVerifying) {
                    return;
                }
            } else if (!snapshotStatus.isRecoverable()) {
                return;
            }
            applySnapshotLocked(snapshot);
            changed = true;
        }
        if (changed) {
            publishState();
        }
    }

    private void applySnapshotLocked(@NonNull TrackingSessionStore.LiveSnapshot snapshot) {
        JourneyStatus snapshotStatus = snapshot.journeyStatus != null
                ? snapshot.journeyStatus : JourneyStatus.INTERRUPTED;
        journeyStatus = snapshotStatus;
        isTracking = snapshot.isTracking;
        isPaused = snapshot.isPaused;
        isVerifying = !snapshot.finalized
                && !snapshot.isTracking
                && (snapshotStatus == JourneyStatus.PENDING_LOCATION_VERIFICATION
                || snapshotStatus == JourneyStatus.WAITING_AT_ORIGIN
                || snapshotStatus == JourneyStatus.WAITING_FOR_DEPARTURE);
        liveState = snapshot.tripState;
        speedKmh = snapshot.isTracking && !snapshot.isPaused
                ? Math.max(0.0, snapshot.speedKmh) : 0.0;
        int maxIndex = orderedStops.size() - 1;
        if (snapshotStatus == JourneyStatus.CANCELLED || maxIndex < 0
                || snapshot.currentStopIndex < 0) {
            currentStopIndex = -1;
        } else {
            currentStopIndex = Math.min(maxIndex, snapshot.currentStopIndex);
        }
        accumulatedDelaySec = Math.max(0L, snapshot.accumulatedDelaySec);
        movingSec = Math.max(0L, snapshot.movingSec);
        dwellSec = Math.max(0L, snapshot.dwellSec);
        trafficSec = Math.max(0L, snapshot.trafficSec);
        trackingQuality = snapshot.trackingQuality != null
                ? snapshot.trackingQuality : TrackingQuality.OK;
        arrivalConfirmationPending = snapshot.arrivalConfirmationPending;
        unexpectedHaltSec = Math.max(0L, snapshot.unexpectedHaltSec);
        slowCongestionSec = Math.max(0L, snapshot.slowCongestionSec);
        distanceToNextStopMeters = snapshot.distanceToNextStopMeters;
        remainingDistanceMeters = Math.max(0.0, snapshot.remainingDistanceMeters);
        progressFraction = Math.max(0.0, Math.min(1.0, snapshot.progressFraction));
        activeHaltReason = snapshot.activeHaltReason != null
                ? snapshot.activeHaltReason : HaltReason.NONE;
        simulated = snapshot.simulated;
        stopConfirmationPending = snapshot.stopConfirmationPending && !snapshot.finalized;
        stopConfirmationAlightingCandidate = stopConfirmationPending
                && snapshot.stopConfirmationAlightingCandidate;
        pendingAlightStopId = stopConfirmationAlightingCandidate
                ? snapshot.pendingAlightStopId : null;
        pendingAlightStopName = stopConfirmationAlightingCandidate
                ? snapshot.pendingAlightStopName : null;
        gpsAvailable = snapshot.gpsAvailable;
        gpsAccuracyMeters = snapshot.gpsAccuracyMeters;
        simulationFeedActive = snapshot.simulationFeedActive && !snapshot.finalized;
        currentHaltDurationSec = Math.max(0L, snapshot.currentHaltDurationSec);
        stationaryWarningActive = snapshot.stationaryWarningActive;
        offRoute = snapshot.offRoute;
        bearingDegrees = snapshot.bearingDegrees;
        currentStopId = snapshot.currentStopId;
        nextStopId = snapshot.nextStopId;
        tripId = snapshot.tripId;
        distanceAlongRouteKm = Math.max(0.0, snapshot.distanceAlongRouteKm);
        distanceTravelledMeters = Math.max(0.0, snapshot.distanceTravelledMeters);
        distanceKm = Math.max(0.0, snapshot.distanceKm);
        topSpeedKmh = Math.max(0.0, snapshot.topSpeedKmh);
        currentLatitude = snapshot.currentLatitude;
        currentLongitude = snapshot.currentLongitude;
        currentLocationTimestampMillis = snapshot.currentLocationTimestampMillis;
        snapshotTimestampMillis = snapshot.timestampMillis;
        noticeMessage = snapshot.noticeMessage != null ? snapshot.noticeMessage : "";
        noticeTimestampMillis = noticeMessage.isEmpty() ? 0L : snapshot.timestampMillis;
        if (snapshot.originDepartureAnchorMillis > 0L
                && snapshotStatus != JourneyStatus.CANCELLED) {
            tripStartMillis = snapshot.originDepartureAnchorMillis;
        } else if (snapshotStatus == JourneyStatus.CANCELLED
                || snapshotStatus == JourneyStatus.PENDING_LOCATION_VERIFICATION) {
            tripStartMillis = 0L;
        }
        if (snapshotStatus == JourneyStatus.CANCELLED) {
            baselineAnchorMillis = 0L;
        } else if (snapshot.requestedAtMillis > 0L) {
            baselineAnchorMillis = snapshot.requestedAtMillis;
        }
        liveStopSnapshots.clear();
        if (snapshot.stops != null) {
            for (TrackingSessionStore.LiveStopSnapshot stopSnapshot : snapshot.stops) {
                if (stopSnapshot != null) {
                    liveStopSnapshots.add(stopSnapshot);
                }
            }
        }
    }

    @Override
    protected void onCleared() {
        TrackingSessionStore.getLiveSnapshot().removeObserver(snapshotObserver);
        super.onCleared();
    }

    /**
     * Updates live telemetry snapshot (designed for Phase 2D's {@code LiveTrackingService}).
     */
    public void updateLiveSnapshot(
            double speedKmh,
            @NonNull TripState state,
            int currentStopIndex,
            long accumulatedDelaySec,
            long movingSec,
            long dwellSec,
            long trafficSec) {
        this.speedKmh = Math.max(0.0, speedKmh);
        this.liveState = state;
        this.currentStopIndex = Math.max(0, currentStopIndex);
        this.accumulatedDelaySec = Math.max(0L, accumulatedDelaySec);
        this.movingSec = Math.max(0L, movingSec);
        this.dwellSec = Math.max(0L, dwellSec);
        this.trafficSec = Math.max(0L, trafficSec);
        publishState();
    }

    private synchronized void publishState() {
        String headerTitle = buildHeaderTitle();
        List<TimelineStopItem> items = buildTimelineItems();
        boolean canConfirm = isVerifying
                && (journeyStatus == JourneyStatus.WAITING_AT_ORIGIN
                || journeyStatus == JourneyStatus.WAITING_FOR_DEPARTURE);
        uiState.postValue(new TimelineUiState(
                headerTitle,
                serviceClass,
                operator,
                busLabel,
                items,
                isTracking,
                isPaused,
                liveState,
                speedKmh,
                movingSec,
                dwellSec,
                trafficSec,
                currentStopIndex,
                accumulatedDelaySec,
                journeyStatus,
                isVerifying,
                noticeMessage,
                noticeTimestampMillis,
                canConfirm,
                tripStartMillis,
                trackingQuality,
                arrivalConfirmationPending,
                unexpectedHaltSec,
                slowCongestionSec,
                distanceToNextStopMeters,
                remainingDistanceMeters,
                progressFraction,
                activeHaltReason,
                simulated,
                routeIssueMessage,
                stopConfirmationPending,
                stopConfirmationAlightingCandidate,
                pendingAlightStopId,
                pendingAlightStopName,
                gpsAvailable,
                gpsAccuracyMeters,
                simulationFeedActive,
                currentHaltDurationSec,
                stationaryWarningActive,
                offRoute,
                bearingDegrees,
                currentStopId,
                nextStopId,
                tripId,
                distanceAlongRouteKm,
                distanceTravelledMeters,
                distanceKm,
                topSpeedKmh,
                currentLatitude,
                currentLongitude,
                currentLocationTimestampMillis,
                snapshotTimestampMillis
        ));
    }

    public boolean hasRouteIssue() {
        return !routeIssueMessage.isEmpty();
    }

    @NonNull
    public String getRouteIssueMessage() {
        return routeIssueMessage;
    }

    private String buildHeaderTitle() {
        if (orderedStops.size() >= 2) {
            StopEntity origin = orderedStops.get(0);
            StopEntity dest = orderedStops.get(orderedStops.size() - 1);
            if (origin.stopCode != null && !origin.stopCode.isEmpty()
                    && dest.stopCode != null && !dest.stopCode.isEmpty()) {
                return origin.stopCode + " \u2192 " + dest.stopCode;
            }
            return origin.stopName + " \u2192 " + dest.stopName;
        }
        return loadedRoute != null ? loadedRoute.routeName : "";
    }

    private List<TimelineStopItem> buildTimelineItems() {
        if (orderedStops.isEmpty() || orderedRouteStops.isEmpty()) {
            return Collections.emptyList();
        }
        ServiceClassProfile profile = ServiceClassProfile.of(serviceClass);
        List<EtaPredictionEngine.RouteStopInput> inputs = new ArrayList<>(orderedStops.size());
        int count = Math.min(orderedStops.size(), orderedRouteStops.size());
        for (int i = 0; i < count; i++) {
            StopEntity s = orderedStops.get(i);
            RouteStopEntity rs = orderedRouteStops.get(i);
            int dwell = profile.expectedDwellSec(s.stopType, s.isFareStage, s.defaultDwellSec);
            inputs.add(new EtaPredictionEngine.RouteStopInput(
                    s.stopId,
                    s.stopType,
                    s.isFareStage,
                    dwell,
                    rs.mapBaselineOffsetSec
            ));
        }

        LocalDateTime now = LocalDateTime.now();
        int dayOfWeek = now.getDayOfWeek().getValue();
        int minuteOfDay = now.getHour() * 60 + now.getMinute();
        long journeyAnchorMillis = resolveBaselineAnchorMillis(
                baselineAnchorMillis, tripStartMillis, System.currentTimeMillis());

        List<EtaPredictionEngine.StopEtaPrediction> predictions = EtaPredictionEngine.predict(
                journeyAnchorMillis,
                serviceClass,
                dayOfWeek,
                minuteOfDay,
                inputs,
                historicalSamples,
                accumulatedDelaySec
        );

        List<TimelineStopItem> items = new ArrayList<>(count);
        int activeIndex = Math.min(Math.max(-1, currentStopIndex), count - 1);
        for (int i = 0; i < count; i++) {
            NodeStatus status;
            if (isTracking || isVerifying) {
                if (activeIndex < 0) {
                    // Pending location verification: no stop is claimed as current yet.
                    status = NodeStatus.UPCOMING;
                } else if (i < activeIndex) {
                    status = NodeStatus.PASSED;
                } else if (i == activeIndex) {
                    status = NodeStatus.CURRENT;
                } else {
                    status = NodeStatus.UPCOMING;
                }
            } else if (journeyStatus == JourneyStatus.COMPLETED
                    || liveState == TripState.ARRIVED) {
                if (activeIndex >= 0 && i < activeIndex) {
                    status = NodeStatus.PASSED;
                } else if (activeIndex >= 0 && i == activeIndex) {
                    status = NodeStatus.CURRENT;
                } else {
                    status = NodeStatus.UPCOMING;
                }
            } else {
                status = (i == 0) ? NodeStatus.CURRENT : NodeStatus.UPCOMING;
            }

            HaltReason haltReason = HaltReason.NONE;
            if (status == NodeStatus.CURRENT && isTracking) {
                if (liveState == TripState.BOARDING_DWELL) {
                    haltReason = HaltReason.BOARDING_DWELL;
                } else if (liveState == TripState.TRAFFIC_BLOCK) {
                    haltReason = HaltReason.TRAFFIC_BLOCK;
                } else if (liveState == TripState.UNEXPECTED_HALT) {
                    haltReason = HaltReason.UNEXPECTED_HALT;
                }
            }

            StopEntity stop = orderedStops.get(i);
            TrackingSessionStore.LiveStopSnapshot liveStop =
                    findLiveStopSnapshot(liveStopSnapshots, i, stop.stopId);
            items.add(new TimelineStopItem(
                    stop,
                    orderedRouteStops.get(i),
                    predictions.get(i),
                    status,
                    haltReason,
                    liveStop
            ));
        }
        return items;
    }

    /**
     * Resolves the baseline anchor for timeline predictions. A live trip keeps the immutable
     * initial request timestamp; only idle previews (no live trip) fall back to the current time.
     */
    static long resolveBaselineAnchorMillis(
            long baselineAnchorMillis, long tripStartMillis, long nowMillis) {
        if (baselineAnchorMillis > 0L) {
            return baselineAnchorMillis;
        }
        if (tripStartMillis > 0L) {
            return tripStartMillis;
        }
        return nowMillis;
    }

    /**
     * True when an existing recoverable, non-finalized snapshot belongs to the given corridor
     * and can be re-attached after Activity recreation without starting a second trip.
     */
    static boolean isReattachableSnapshot(
            @Nullable TrackingSessionStore.LiveSnapshot snapshot,
            @Nullable String routeId) {
        return snapshot != null
                && !snapshot.finalized
                && snapshot.journeyStatus != null
                && snapshot.journeyStatus.isRecoverable()
                && routeId != null
                && snapshot.routeId != null
                && routeId.equals(snapshot.routeId);
    }

    /**
     * Resolves the live per-stop snapshot for a timeline row by index and stop identity so a
     * stale snapshot for a different corridor/order is never rendered against another stop.
     */
    @Nullable
    static TrackingSessionStore.LiveStopSnapshot findLiveStopSnapshot(
            @NonNull List<TrackingSessionStore.LiveStopSnapshot> snapshots,
            int index,
            @NonNull String stopId) {
        if (snapshots.isEmpty()) {
            return null;
        }
        if (index >= 0 && index < snapshots.size()) {
            TrackingSessionStore.LiveStopSnapshot indexed = snapshots.get(index);
            if (indexed != null && stopId.equals(indexed.stopId)) {
                return indexed;
            }
        }
        for (TrackingSessionStore.LiveStopSnapshot snapshot : snapshots) {
            if (snapshot != null && stopId.equals(snapshot.stopId)) {
                return snapshot;
            }
        }
        return null;
    }
}
