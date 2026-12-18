package com.titandev.runtime.ui.timeline;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.domain.EtaPredictionEngine;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;
import com.titandev.runtime.domain.TripState;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * ViewModel for {@link TimelineActivity}.
 * Loads corridor stops, computes cold-start-safe baseline ETAs via {@link EtaPredictionEngine},
 * and exposes {@link #updateLiveSnapshot} for Phase 2D's {@code LiveTrackingService}.
 */
public class TimelineViewModel extends AndroidViewModel {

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
                long trafficSec) {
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
        }
    }

    private final AppDatabase db;
    private final MutableLiveData<TimelineUiState> uiState = new MutableLiveData<>();

    @Nullable
    private RouteEntity loadedRoute;
    private final List<StopEntity> orderedStops = new ArrayList<>();
    private final List<RouteStopEntity> orderedRouteStops = new ArrayList<>();

    private ServiceClass serviceClass = ServiceClass.ORD;
    private Operator operator = Operator.KSRTC;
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
        this.db = AppDatabase.getInstance(application);
    }

    public LiveData<TimelineUiState> getUiState() {
        return uiState;
    }

    public void loadRoute(@Nullable String routeId) {
        if (routeId == null || routeId.trim().isEmpty()) {
            publishState();
            return;
        }
        new AppExecutors().diskIO().execute(() -> {
            RouteEntity route = db.routeDao().getRouteByIdSync(routeId);
            List<RouteStopEntity> routeStops = db.routeDao().getRouteStopsSync(routeId);
            List<StopEntity> stops = new ArrayList<>();
            if (routeStops != null) {
                for (RouteStopEntity rs : routeStops) {
                    StopEntity s = db.stopDao().getByIdSync(rs.stopId);
                    if (s != null) {
                        stops.add(s);
                    }
                }
            }
            synchronized (this) {
                loadedRoute = route;
                orderedRouteStops.clear();
                if (routeStops != null) {
                    orderedRouteStops.addAll(routeStops);
                }
                orderedStops.clear();
                orderedStops.addAll(stops);
                tripStartMillis = System.currentTimeMillis();
            }
            publishState();
        });
    }

    public void cycleServiceClass() {
        ServiceClass[] values = ServiceClass.values();
        serviceClass = values[(serviceClass.ordinal() + 1) % values.length];
        publishState();
    }

    public void cycleOperator() {
        Operator[] values = Operator.values();
        operator = values[(operator.ordinal() + 1) % values.length];
        publishState();
    }

    public void startLiveTrip() {
        isTracking = true;
        isPaused = false;
        liveState = TripState.MOVING;
        tripStartMillis = System.currentTimeMillis();
        currentStopIndex = 0;
        accumulatedDelaySec = 0L;
        movingSec = 0L;
        dwellSec = 0L;
        trafficSec = 0L;
        publishState();
    }

    public void pauseOrResumeTrip() {
        if (!isTracking) {
            return;
        }
        isPaused = !isPaused;
        publishState();
    }

    public void stopLiveTrip() {
        isTracking = false;
        isPaused = false;
        speedKmh = 0.0;
        liveState = TripState.ARRIVED;
        publishState();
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
                trafficSec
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
                Collections.emptyList(),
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
