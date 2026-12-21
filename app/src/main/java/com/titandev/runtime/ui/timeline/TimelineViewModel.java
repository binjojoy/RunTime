package com.titandev.runtime.ui.timeline;

import android.app.Application;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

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
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;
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

        public TimelineStopItem(
                StopEntity stop,
                RouteStopEntity routeStop,
                EtaPredictionEngine.StopEtaPrediction prediction,
                NodeStatus nodeStatus,
                HaltReason haltReason) {
            this.stop = stop;
            this.routeStop = routeStop;
            this.prediction = prediction;
            this.nodeStatus = nodeStatus;
            this.haltReason = haltReason;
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
                long accumulatedDelaySec) {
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
    private final List<BusEntity> availableBuses = new ArrayList<>();
    private int routeLoadGeneration = 0;
    private int selectedBusIndex = -1;

    private ServiceClass serviceClass = ServiceClass.ORD;
    private Operator operator = Operator.KSRTC;
    @Nullable
    private Long selectedBusId;
    private String busLabel = "";
    private long tripStartMillis = System.currentTimeMillis();

    private boolean isTracking = false;
    private boolean isPaused = false;
    private TripState liveState = TripState.MOVING;
    private double speedKmh = 0.0;
    private int currentStopIndex = 0;
    private long accumulatedDelaySec = 0L;
    private long movingSec = 0L;
    private long dwellSec = 0L;
    private long trafficSec = 0L;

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
        if (routeId == null || routeId.trim().isEmpty()) {
            publishState();
            return;
        }
        final String targetRouteId = routeId;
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
                    historicalSamples.clear();
                    historicalSamples.addAll(samplesForRoute);
                    availableBuses.clear();
                    availableBuses.addAll(busesForRoute);
                    selectedBusIndex = availableBuses.isEmpty() ? -1 : 0;
                    applySelectedBusLocked();
                    tripStartMillis = System.currentTimeMillis();

                    // If a live tracking session is already running for this corridor,
                    // re-attach to its latest snapshot after Activity recreation.
                    if (!isTracking) {
                        TrackingSessionStore.LiveSnapshot current =
                                TrackingSessionStore.getCurrentSnapshot();
                        if (current != null
                                && current.isTracking
                                && route != null
                                && route.routeId.equals(current.routeId)) {
                            applySnapshotLocked(current);
                        }
                    }
                }
                publishState();
            });
        });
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
                        || trip.isManualEntry || trip.isSyntheticDebugData) {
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
                                    log.isManuallyEdited);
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
            if (isTracking) {
                return;
            }
            ServiceClass[] values = ServiceClass.values();
            serviceClass = values[(serviceClass.ordinal() + 1) % values.length];
        }
        publishState();
    }

    public void cycleOperator() {
        synchronized (this) {
            if (isTracking) {
                return;
            }
            Operator[] values = Operator.values();
            operator = values[(operator.ordinal() + 1) % values.length];
        }
        publishState();
    }

    public void cycleBus() {
        synchronized (this) {
            if (isTracking || availableBuses.isEmpty()) {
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
            return loadedRoute != null && !orderedStops.isEmpty() && !orderedRouteStops.isEmpty();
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
     * Resets local live trip state optimistically before TimelineActivity launches
     * {@link LiveTrackingService} with ContextCompat.startForegroundService.
     */
    public boolean startLiveTrip() {
        synchronized (this) {
            if (loadedRoute == null || orderedStops.isEmpty() || orderedRouteStops.isEmpty()) {
                return false;
            }
            isTracking = true;
            isPaused = false;
            liveState = TripState.MOVING;
            tripStartMillis = System.currentTimeMillis();
            currentStopIndex = 0;
            accumulatedDelaySec = 0L;
            movingSec = 0L;
            dwellSec = 0L;
            trafficSec = 0L;
            speedKmh = 0.0;
        }
        publishState();
        return true;
    }

    public void pauseOrResumeTrip() {
        boolean targetPaused;
        synchronized (this) {
            if (!isTracking) {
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

    public void stopLiveTrip() {
        String routeId;
        synchronized (this) {
            if (!isTracking) {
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
            isTracking = false;
            isPaused = false;
            speedKmh = 0.0;
            liveState = TripState.ARRIVED;
        }
        publishState();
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
            boolean acceptFinal = snapshot.finalized && isTracking;
            if (!snapshot.isTracking && !acceptFinal) {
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
        isTracking = snapshot.isTracking;
        isPaused = snapshot.isPaused;
        liveState = snapshot.tripState;
        speedKmh = Math.max(0.0, snapshot.speedKmh);
        currentStopIndex = Math.max(0, snapshot.currentStopIndex);
        accumulatedDelaySec = Math.max(0L, snapshot.accumulatedDelaySec);
        movingSec = Math.max(0L, snapshot.movingSec);
        dwellSec = Math.max(0L, snapshot.dwellSec);
        trafficSec = Math.max(0L, snapshot.trafficSec);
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
                accumulatedDelaySec
        ));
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

        List<EtaPredictionEngine.StopEtaPrediction> predictions = EtaPredictionEngine.predict(
                tripStartMillis,
                serviceClass,
                dayOfWeek,
                minuteOfDay,
                inputs,
                historicalSamples,
                accumulatedDelaySec
        );

        List<TimelineStopItem> items = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            NodeStatus status;
            if (!isTracking && liveState != TripState.ARRIVED) {
                status = (i == 0) ? NodeStatus.CURRENT : NodeStatus.UPCOMING;
            } else if (i < currentStopIndex) {
                status = NodeStatus.PASSED;
            } else if (i == currentStopIndex) {
                status = NodeStatus.CURRENT;
            } else {
                status = NodeStatus.UPCOMING;
            }

            HaltReason haltReason = HaltReason.NONE;
            if (status == NodeStatus.CURRENT && isTracking) {
                if (liveState == TripState.BOARDING_DWELL) {
                    haltReason = HaltReason.BOARDING_DWELL;
                } else if (liveState == TripState.TRAFFIC_BLOCK) {
                    haltReason = HaltReason.TRAFFIC_BLOCK;
                }
            }

            items.add(new TimelineStopItem(
                    orderedStops.get(i),
                    orderedRouteStops.get(i),
                    predictions.get(i),
                    status,
                    haltReason
            ));
        }
        return items;
    }
}
