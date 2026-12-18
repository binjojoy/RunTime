package com.titandev.runtime.tracking;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.os.Build;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.telephony.CellIdentityGsm;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellIdentityWcdma;
import android.telephony.CellInfo;
import android.telephony.CellInfoGsm;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.CellInfoWcdma;
import android.telephony.TelephonyManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.domain.GeoMath;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.PolylineCodec;
import com.titandev.runtime.domain.RouteSnapper;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;
import com.titandev.runtime.domain.TrafficAndHaltAnalyzer;
import com.titandev.runtime.domain.TripState;
import com.titandev.runtime.ui.timeline.TimelineActivity;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Foreground location service for background live trip recording.
 * Feeds fused GPS fixes into {@link RouteSnapper} and {@link TrafficAndHaltAnalyzer},
 * persists {@link TripEntity} / {@link StopTimeLogEntity} rows on disk I/O, and publishes
 * live snapshots through {@link TrackingSessionStore}.
 */
public class LiveTrackingService extends Service {

    public static final String CHANNEL_ID = "runtime_live_tracking";
    public static final int NOTIFICATION_ID = 4201;

    public static final String ACTION_START = "com.titandev.runtime.action.START_TRACKING";
    public static final String ACTION_PAUSE = "com.titandev.runtime.action.PAUSE_TRACKING";
    public static final String ACTION_RESUME = "com.titandev.runtime.action.RESUME_TRACKING";
    public static final String ACTION_STOP = "com.titandev.runtime.action.STOP_TRACKING";

    private static final String EXTRA_ROUTE_ID = "extra_route_id";
    private static final String EXTRA_SERVICE_CLASS = "extra_service_class";
    private static final String EXTRA_OPERATOR = "extra_operator";
    private static final String EXTRA_BUS_ID = "extra_bus_id";

    private static final int REQ_CONTENT = 4201;
    private static final int REQ_PAUSE = 4202;
    private static final int REQ_RESUME = 4203;
    private static final int REQ_STOP = 4204;

    private static final long LOCATION_INTERVAL_MS = 3000L;
    private static final long MIN_UPDATE_INTERVAL_MS = 2000L;
    private static final long NOTIFICATION_THROTTLE_MS = 5000L;

    private AppDatabase db;
    private AppExecutors executors;
    private AppPreferences prefs;
    private FusedLocationProviderClient fusedLocationClient;
    private LocationRequest locationRequest;
    private LocationCallback locationCallback;

    private volatile int sessionGeneration = 0;
    private boolean destroyed = false;
    private boolean sessionInitialized = false;
    private boolean sessionActive = false;
    private boolean paused = false;
    private boolean finalizing = false;

    @Nullable
    private String routeId;
    private ServiceClass serviceClass = ServiceClass.ORD;
    private Operator operator = Operator.KSRTC;
    @Nullable
    private Long busId;
    private long tripId = -1L;
    private long startTimeMillis = 0L;
    private long mapBaselineDurationSec = 0L;
    private String routeTitle = "";

    private List<LatLngPoint> routePolyline = Collections.emptyList();
    private List<RouteSnapper.StopNode> stopNodes = new ArrayList<>();
    private List<StopEntity> orderedStops = new ArrayList<>();
    private List<RouteStopEntity> orderedRouteStops = new ArrayList<>();
    private int[] expectedDwellSec = new int[0];
    private long[] predictedReachMillis = new long[0];
    private long[] predictedLeaveMillis = new long[0];

    @Nullable
    private TrafficAndHaltAnalyzer analyzer;
    private double stopRadiusMeters = AppPreferences.DEFAULT_STOP_RADIUS_METERS;
    private long stationaryWarningSec = AppPreferences.DEFAULT_STATIONARY_WARNING_SEC;

    private boolean locationUpdatesRequested = false;
    @Nullable
    private Location previousLocation;
    private long lastTickElapsedMillis = 0L;
    private double lastReportedSpeedKmh = 0.0;
    private double topSpeedKmh = 0.0;
    private double totalDistanceMeters = 0.0;
    private double lastProgressFraction = 0.0;
    private boolean lastOffRoute = false;

    private int insideStopIndex = -1;
    private int lastReachedStopIndex = -1;
    private int currentStopIndex = 0;
    private long lastLeaveMovingSec = 0L;
    private long lastLeaveTrafficSec = 0L;
    private HaltReason lastObservedHaltAtStop = HaltReason.NONE;
    @Nullable
    private StopLogHandle activeStopLog;

    @Nullable
    private TrackingSessionStore.LiveSnapshot lastSnapshot;
    private long lastNotificationElapsedMillis = 0L;

    private static final class StopLogHandle {
        long logId = -1L;
        int stopIndex;
        StopTimeLogEntity entity;
    }

    // ---------------------------------------------------------------------
    // Intent builders
    // ---------------------------------------------------------------------

    public static Intent buildStartIntent(
            @NonNull Context context,
            @NonNull String routeId,
            @NonNull ServiceClass serviceClass,
            @NonNull Operator operator,
            @Nullable Long busId) {
        Intent intent = new Intent(context, LiveTrackingService.class);
        intent.setAction(ACTION_START);
        intent.putExtra(EXTRA_ROUTE_ID, routeId);
        intent.putExtra(EXTRA_SERVICE_CLASS, serviceClass.name());
        intent.putExtra(EXTRA_OPERATOR, operator.name());
        if (busId != null) {
            intent.putExtra(EXTRA_BUS_ID, busId);
        }
        return intent;
    }

    public static Intent buildPauseResumeIntent(@NonNull Context context, boolean pause) {
        Intent intent = new Intent(context, LiveTrackingService.class);
        intent.setAction(pause ? ACTION_PAUSE : ACTION_RESUME);
        return intent;
    }

    public static Intent buildStopIntent(@NonNull Context context) {
        Intent intent = new Intent(context, LiveTrackingService.class);
        intent.setAction(ACTION_STOP);
        return intent;
    }

    public static Intent buildStopIntent(@NonNull Context context, @Nullable String routeId) {
        Intent intent = buildStopIntent(context);
        if (routeId != null) {
            intent.putExtra(EXTRA_ROUTE_ID, routeId);
        }
        return intent;
    }

    // ---------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        RunTimeApplication app = (RunTimeApplication) getApplication();
        db = app.getDatabase();
        executors = app.getExecutors();
        prefs = app.getPreferences();

        createNotificationChannel();

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        locationRequest = new LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY, LOCATION_INTERVAL_MS)
                .setMinUpdateIntervalMillis(MIN_UPDATE_INTERVAL_MS)
                .setMinUpdateDistanceMeters(0f)
                .build();
        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                Location last = locationResult.getLastLocation();
                if (last != null) {
                    handleLocation(last);
                }
            }
        };
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            if (!sessionInitialized) {
                stopSelf();
            }
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_START.equals(action)) {
            handleStart(intent);
        } else if (ACTION_PAUSE.equals(action)) {
            if (!sessionInitialized) {
                stopSelf();
            } else {
                handlePauseResume(true);
            }
        } else if (ACTION_RESUME.equals(action)) {
            if (!sessionInitialized) {
                stopSelf();
            } else {
                handlePauseResume(false);
            }
        } else if (ACTION_STOP.equals(action)) {
            handleStop(intent);
        } else if (!sessionInitialized) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        stopLocationUpdates();
        if (sessionInitialized && !finalizing) {
            finalizeSession(true);
        }
        super.onDestroy();
    }

    // ---------------------------------------------------------------------
    // Start / corridor load
    // ---------------------------------------------------------------------

    private void handleStart(@NonNull Intent intent) {
        if (sessionInitialized) {
            updateNotification(true);
            return;
        }
        String routeIdExtra = intent.getStringExtra(EXTRA_ROUTE_ID);
        if (routeIdExtra == null || routeIdExtra.trim().isEmpty()) {
            // Still honor the startForegroundService contract before stopping.
            try {
                startForegroundCompat(buildNotification(null));
            } catch (SecurityException ignored) {
                // Fall through to stop.
            }
            stopForegroundAndStopSelf();
            return;
        }

        ServiceClass parsedClass = ServiceClass.ORD;
        String classExtra = intent.getStringExtra(EXTRA_SERVICE_CLASS);
        if (classExtra != null) {
            try {
                parsedClass = ServiceClass.valueOf(classExtra);
            } catch (IllegalArgumentException ignored) {
                parsedClass = ServiceClass.ORD;
            }
        }
        Operator parsedOperator = Operator.KSRTC;
        String operatorExtra = intent.getStringExtra(EXTRA_OPERATOR);
        if (operatorExtra != null) {
            try {
                parsedOperator = Operator.valueOf(operatorExtra);
            } catch (IllegalArgumentException ignored) {
                parsedOperator = Operator.KSRTC;
            }
        }
        Long parsedBusId = null;
        if (intent.hasExtra(EXTRA_BUS_ID)) {
            long rawBusId = intent.getLongExtra(EXTRA_BUS_ID, -1L);
            if (rawBusId > 0L) {
                parsedBusId = rawBusId;
            }
        }

        resetSessionState();
        routeId = routeIdExtra.trim();
        serviceClass = parsedClass;
        operator = parsedOperator;
        busId = parsedBusId;
        startTimeMillis = System.currentTimeMillis();
        stopRadiusMeters = prefs.getStopRadiusMeters();
        stationaryWarningSec = prefs.getStationaryWarningSec();
        analyzer = new TrafficAndHaltAnalyzer(stopRadiusMeters, stationaryWarningSec);
        lastTickElapsedMillis = SystemClock.elapsedRealtime();
        sessionInitialized = true;
        sessionActive = false;
        paused = false;
        finalizing = false;

        try {
            startForegroundCompat(buildNotification(null));
        } catch (SecurityException e) {
            sessionInitialized = false;
            stopSelf();
            return;
        }
        lastNotificationElapsedMillis = SystemClock.elapsedRealtime();
        publishSnapshot(false);
        loadCorridorAsync();
    }

    private void loadCorridorAsync() {
        final int generation = sessionGeneration;
        final String targetRouteId = routeId;
        if (targetRouteId == null) {
            return;
        }
        final long tripStart = startTimeMillis;
        final ServiceClass sc = serviceClass;
        final Operator op = operator;
        final Long busIdForTrip = busId;

        executors.diskIO().execute(() -> {
            if (generation != sessionGeneration) {
                return;
            }
            RouteEntity route = db.routeDao().getRouteByIdSync(targetRouteId);
            List<RouteStopEntity> routeStops = db.routeDao().getRouteStopsSync(targetRouteId);
            List<StopEntity> stops = new ArrayList<>();
            if (routeStops != null) {
                for (RouteStopEntity rs : routeStops) {
                    StopEntity stop = db.stopDao().getByIdSync(rs.stopId);
                    if (stop != null) {
                        stops.add(stop);
                    }
                }
            }
            boolean valid = route != null
                    && routeStops != null
                    && !routeStops.isEmpty()
                    && stops.size() == routeStops.size();
            long insertedTripId = -1L;
            if (valid && generation == sessionGeneration) {
                int dayOfWeek = Instant.ofEpochMilli(tripStart)
                        .atZone(ZoneId.systemDefault())
                        .getDayOfWeek()
                        .getValue();
                String startStopId = stops.get(0).stopId;
                String endStopId = stops.get(stops.size() - 1).stopId;
                TripEntity trip = new TripEntity(
                        route.routeId,
                        busIdForTrip,
                        op,
                        sc,
                        startStopId,
                        endStopId,
                        tripStart,
                        tripStart,
                        dayOfWeek,
                        0L,
                        0L,
                        0L,
                        0.0,
                        0.0,
                        route.mapBaselineDurationSec,
                        false,
                        false
                );
                insertedTripId = db.tripDao().insert(trip);
            }
            final boolean corridorValid = valid;
            final long newTripId = insertedTripId;
            final RouteEntity loadedRoute = route;
            final List<RouteStopEntity> loadedRouteStops = routeStops != null
                    ? new ArrayList<>(routeStops) : new ArrayList<>();
            final List<StopEntity> loadedStops = new ArrayList<>(stops);

            executors.mainThread().execute(() -> onCorridorLoaded(
                    generation, corridorValid, newTripId, loadedRoute, loadedRouteStops, loadedStops));
        });
    }

    private void onCorridorLoaded(
            int generation,
            boolean valid,
            long newTripId,
            @Nullable RouteEntity route,
            List<RouteStopEntity> routeStops,
            List<StopEntity> stops) {
        if (destroyed || generation != sessionGeneration || !sessionInitialized) {
            return;
        }
        if (!valid || route == null || stops.isEmpty() || routeStops.isEmpty()) {
            sessionActive = false;
            sessionInitialized = false;
            publishFinalSnapshot(0L, 0L, 0L, 0.0, 0.0);
            stopForegroundAndStopSelf();
            return;
        }

        tripId = newTripId;
        mapBaselineDurationSec = route.mapBaselineDurationSec;
        routeTitle = route.routeName != null ? route.routeName : "";
        routePolyline = PolylineCodec.decode(route.routePolylineEncoded);
        orderedStops = new ArrayList<>(stops);
        orderedRouteStops = new ArrayList<>(routeStops);

        int count = Math.min(orderedStops.size(), orderedRouteStops.size());
        List<RouteSnapper.StopNode> nodes = new ArrayList<>(count);
        expectedDwellSec = new int[count];
        predictedReachMillis = new long[count];
        predictedLeaveMillis = new long[count];
        ServiceClassProfile profile = ServiceClassProfile.of(serviceClass);
        long cumulativeDwellSec = 0L;

        for (int i = 0; i < count; i++) {
            StopEntity stop = orderedStops.get(i);
            RouteStopEntity routeStop = orderedRouteStops.get(i);
            nodes.add(new RouteSnapper.StopNode(
                    stop.stopId,
                    stop.latitude,
                    stop.longitude,
                    routeStop.distanceFromOriginKm));
            int dwell = profile.expectedDwellSec(stop.stopType, stop.isFareStage, stop.defaultDwellSec);
            expectedDwellSec[i] = dwell;
            boolean isTerminal = (i == 0 || i == count - 1);
            int baselineDwell = isTerminal ? 0 : dwell;
            long scaledRunningSec = profile.computeRunningDurationSec(routeStop.mapBaselineOffsetSec);
            long reachMillis = startTimeMillis + (scaledRunningSec + cumulativeDwellSec) * 1000L;
            predictedReachMillis[i] = reachMillis;
            predictedLeaveMillis[i] = reachMillis + baselineDwell * 1000L;
            cumulativeDwellSec += baselineDwell;
        }

        stopNodes = nodes;
        currentStopIndex = 0;
        sessionActive = true;
        updateNotification(true);

        if (!hasLocationPermission()) {
            finalizeSession(false);
            return;
        }
        requestLocationUpdates();
    }

    private void requestLocationUpdates() {
        if (locationUpdatesRequested) {
            return;
        }
        if (!hasLocationPermission()) {
            finalizeSession(false);
            return;
        }
        try {
            fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper());
            locationUpdatesRequested = true;
        } catch (SecurityException e) {
            finalizeSession(false);
        }
    }

    private void stopLocationUpdates() {
        if (locationUpdatesRequested && fusedLocationClient != null && locationCallback != null) {
            try {
                fusedLocationClient.removeLocationUpdates(locationCallback);
            } catch (RuntimeException ignored) {
                // Best effort cleanup.
            }
            locationUpdatesRequested = false;
        }
    }

    // ---------------------------------------------------------------------
    // Pause / resume / stop
    // ---------------------------------------------------------------------

    private void handlePauseResume(boolean pause) {
        if (!sessionInitialized) {
            return;
        }
        if (paused != pause) {
            paused = pause;
            previousLocation = null;
            lastTickElapsedMillis = SystemClock.elapsedRealtime();
            if (paused) {
                lastReportedSpeedKmh = 0.0;
            }
        }
        publishSnapshot(false);
        updateNotification(true);
    }

    private void handleStop(@Nullable Intent intent) {
        if (!sessionInitialized) {
            String fallbackRoute = intent != null ? intent.getStringExtra(EXTRA_ROUTE_ID) : null;
            if (fallbackRoute != null && !fallbackRoute.trim().isEmpty()) {
                routeId = fallbackRoute.trim();
                paused = false;
                lastReportedSpeedKmh = 0.0;
                publishFinalSnapshot(0L, 0L, 0L, 0.0, 0.0);
            }
            stopSelf();
            return;
        }
        finalizeSession(true);
    }

    private void finalizeSession(boolean persistTrip) {
        if (finalizing) {
            return;
        }
        finalizing = true;
        sessionGeneration++;
        stopLocationUpdates();

        long nowMillis = System.currentTimeMillis();
        if (insideStopIndex >= 0) {
            if (activeStopLog != null) {
                leaveStop(insideStopIndex, nowMillis);
            }
            insideStopIndex = -1;
        }

        TrafficAndHaltAnalyzer.AnalysisSnapshot analysis =
                analyzer != null ? analyzer.snapshot() : null;
        final long movingSec = analysis != null ? analysis.totalMovingSec : 0L;
        final long dwellSec = analysis != null ? analysis.totalStopDwellSec : 0L;
        final long trafficSec = analysis != null ? analysis.totalTrafficDelaySec : 0L;

        double avgSpeed = 0.0;
        if (movingSec > 0) {
            avgSpeed = (totalDistanceMeters / 1000.0) / (movingSec / 3600.0);
        } else if (nowMillis > startTimeMillis) {
            double hours = (nowMillis - startTimeMillis) / 3600000.0;
            if (hours > 0.0) {
                avgSpeed = (totalDistanceMeters / 1000.0) / hours;
            }
        }
        if (topSpeedKmh > 0.0 && avgSpeed > topSpeedKmh) {
            avgSpeed = topSpeedKmh;
        }
        final double finalAvgSpeed = avgSpeed;
        final double finalTopSpeed = topSpeedKmh;
        final long finalTripId = tripId;
        final long endTimeMillis = nowMillis;

        if (persistTrip && finalTripId > 0) {
            executors.diskIO().execute(() -> {
                TripEntity existing = db.tripDao().getByIdSync(finalTripId);
                if (existing != null) {
                    existing.endTimeMillis = endTimeMillis;
                    existing.totalMovingSec = movingSec;
                    existing.totalStopDwellSec = dwellSec;
                    existing.totalTrafficDelaySec = trafficSec;
                    existing.avgSpeedKmh = finalAvgSpeed;
                    existing.topSpeedKmh = finalTopSpeed;
                    existing.mapBaselineDurationSec = mapBaselineDurationSec;
                    db.tripDao().update(existing);
                }
            });
        }

        lastReportedSpeedKmh = 0.0;
        publishFinalSnapshot(movingSec, dwellSec, trafficSec, finalAvgSpeed, finalTopSpeed);
        sessionActive = false;
        sessionInitialized = false;
        paused = false;
        stopForegroundAndStopSelf();
    }

    private void stopForegroundAndStopSelf() {
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    // ---------------------------------------------------------------------
    // Location processing
    // ---------------------------------------------------------------------

    private void handleLocation(@NonNull Location location) {
        if (!sessionActive || finalizing || destroyed || analyzer == null || stopNodes.isEmpty()) {
            return;
        }
        long nowElapsed = SystemClock.elapsedRealtime();
        if (paused) {
            previousLocation = location;
            lastTickElapsedMillis = nowElapsed;
            return;
        }

        double speedKmh;
        if (location.hasSpeed() && !Float.isNaN(location.getSpeed())) {
            speedKmh = Math.max(0.0, location.getSpeed() * 3.6);
        } else if (previousLocation != null) {
            double dist = GeoMath.haversineMeters(
                    previousLocation.getLatitude(), previousLocation.getLongitude(),
                    location.getLatitude(), location.getLongitude());
            double dtSec = Math.max(1.0, (nowElapsed - lastTickElapsedMillis) / 1000.0);
            speedKmh = (dist / dtSec) * 3.6;
        } else {
            speedKmh = 0.0;
        }

        if (previousLocation != null) {
            double segDist = GeoMath.haversineMeters(
                    previousLocation.getLatitude(), previousLocation.getLongitude(),
                    location.getLatitude(), location.getLongitude());
            if (segDist > 0.0 && segDist < 500.0) {
                totalDistanceMeters += segDist;
            }
        }
        previousLocation = location;
        lastReportedSpeedKmh = speedKmh;
        topSpeedKmh = Math.max(topSpeedKmh, speedKmh);

        long deltaSec = (nowElapsed - lastTickElapsedMillis) / 1000L;
        if (deltaSec <= 0) {
            return;
        }
        lastTickElapsedMillis = nowElapsed;

        long nowMillis = System.currentTimeMillis();
        RouteSnapper.SnapResult snap = RouteSnapper.snap(
                location.getLatitude(), location.getLongitude(), routePolyline, stopNodes);
        lastProgressFraction = snap.progressFraction;
        lastOffRoute = snap.offRoute;

        int nearestIndex = snap.nearestStopIndex;
        boolean validNearest = nearestIndex >= 0 && nearestIndex < orderedStops.size();
        double distToNearest = validNearest ? snap.distanceToNearestStopMeters : Double.MAX_VALUE;
        int expectedDwell = validNearest ? expectedDwellSec[nearestIndex] : 0;
        boolean isDestination = validNearest
                && orderedStops.size() > 1
                && nearestIndex == orderedStops.size() - 1;

        TrafficAndHaltAnalyzer.AnalysisSnapshot analysis = analyzer.onTick(
                deltaSec, speedKmh, distToNearest, expectedDwell, isDestination, false);

        updateStopPresence(validNearest, nearestIndex, distToNearest, nowMillis);

        if (insideStopIndex >= 0) {
            if (analysis.activeHaltReason == HaltReason.TRAFFIC_BLOCK) {
                lastObservedHaltAtStop = HaltReason.TRAFFIC_BLOCK;
            } else if (analysis.activeHaltReason == HaltReason.BOARDING_DWELL
                    && lastObservedHaltAtStop == HaltReason.NONE) {
                lastObservedHaltAtStop = HaltReason.BOARDING_DWELL;
            }
        }

        if (analysis.state == TripState.ARRIVED) {
            currentStopIndex = Math.max(0, orderedStops.size() - 1);
            finalizeSession(true);
            return;
        }

        publishSnapshot(false);
        maybeUpdateNotification();
    }

    private void updateStopPresence(
            boolean validNearest,
            int nearestIndex,
            double distToNearest,
            long nowMillis) {
        boolean insideAny = validNearest && distToNearest <= stopRadiusMeters;
        if (insideAny) {
            if (insideStopIndex == nearestIndex) {
                currentStopIndex = nearestIndex;
            } else if (insideStopIndex >= 0) {
                leaveStop(insideStopIndex, nowMillis);
                insideStopIndex = -1;
                reachStop(nearestIndex, nowMillis);
            } else if (nearestIndex > lastReachedStopIndex) {
                reachStop(nearestIndex, nowMillis);
            }
        } else if (insideStopIndex >= 0) {
            leaveStop(insideStopIndex, nowMillis);
            insideStopIndex = -1;
        }

        if (insideStopIndex >= 0) {
            currentStopIndex = insideStopIndex;
        } else if (lastReachedStopIndex >= 0) {
            currentStopIndex = Math.min(lastReachedStopIndex + 1, orderedStops.size() - 1);
        } else if (validNearest) {
            currentStopIndex = Math.min(Math.max(0, nearestIndex), orderedStops.size() - 1);
        }
    }

    private void reachStop(int stopIndex, long nowMillis) {
        if (stopIndex < 0 || stopIndex >= orderedStops.size()) {
            return;
        }
        insideStopIndex = stopIndex;
        lastReachedStopIndex = Math.max(lastReachedStopIndex, stopIndex);
        currentStopIndex = stopIndex;
        lastObservedHaltAtStop = HaltReason.NONE;

        StopEntity stop = orderedStops.get(stopIndex);
        String cellId = readCellIdSafely();
        long movingNow = analyzer != null ? analyzer.getTotalMovingSec() : lastLeaveMovingSec;
        long trafficNow = analyzer != null ? analyzer.getTotalTrafficDelaySec() : lastLeaveTrafficSec;
        long segmentMovingSec = Math.max(0L, movingNow - lastLeaveMovingSec);
        long segmentTrafficSec = Math.max(0L, trafficNow - lastLeaveTrafficSec);
        long predictedReach = stopIndex < predictedReachMillis.length
                ? predictedReachMillis[stopIndex] : nowMillis;
        long predictedLeave = stopIndex < predictedLeaveMillis.length
                ? predictedLeaveMillis[stopIndex] : nowMillis;

        StopTimeLogEntity entity = new StopTimeLogEntity(
                tripId,
                stop.stopId,
                predictedReach,
                predictedLeave,
                nowMillis,
                0L,
                segmentMovingSec,
                segmentTrafficSec,
                HaltReason.NONE,
                cellId,
                false
        );

        StopLogHandle handle = new StopLogHandle();
        handle.stopIndex = stopIndex;
        handle.entity = entity;
        activeStopLog = handle;

        final StopTimeLogEntity insertCopy = copyLogEntity(entity);
        executors.diskIO().execute(() -> {
            long insertedId = db.stopTimeLogDao().insert(insertCopy);
            handle.logId = insertedId;
        });
    }

    private void leaveStop(int stopIndex, long nowMillis) {
        StopLogHandle handle = activeStopLog;
        activeStopLog = null;
        HaltReason reason = lastObservedHaltAtStop;
        lastObservedHaltAtStop = HaltReason.NONE;

        long leaveMovingSec = analyzer != null ? analyzer.getTotalMovingSec() : lastLeaveMovingSec;
        long leaveTrafficSec = analyzer != null ? analyzer.getTotalTrafficDelaySec() : lastLeaveTrafficSec;

        if (handle == null || handle.stopIndex != stopIndex) {
            lastLeaveMovingSec = leaveMovingSec;
            lastLeaveTrafficSec = leaveTrafficSec;
            return;
        }

        String leaveCellId = readCellIdSafely();
        final StopTimeLogEntity updateEntity = copyLogEntity(handle.entity);
        updateEntity.actualLeaveMillis = nowMillis;
        updateEntity.haltReason = reason;
        if (leaveCellId != null && !leaveCellId.isEmpty()) {
            updateEntity.observedCellId = leaveCellId;
        }
        final StopLogHandle handleRef = handle;
        executors.diskIO().execute(() -> {
            long id = handleRef.logId;
            if (id > 0) {
                updateEntity.logId = id;
                db.stopTimeLogDao().update(updateEntity);
            } else {
                long insertedId = db.stopTimeLogDao().insert(updateEntity);
                updateEntity.logId = insertedId;
            }
        });

        lastLeaveMovingSec = leaveMovingSec;
        lastLeaveTrafficSec = leaveTrafficSec;
    }

    private static StopTimeLogEntity copyLogEntity(@NonNull StopTimeLogEntity source) {
        StopTimeLogEntity copy = new StopTimeLogEntity(
                source.tripId,
                source.stopId,
                source.predictedReachMillis,
                source.predictedLeaveMillis,
                source.actualReachMillis,
                source.actualLeaveMillis,
                source.segmentMovingSec,
                source.segmentTrafficDelaySec,
                source.haltReason,
                source.observedCellId,
                source.isManuallyEdited
        );
        copy.logId = source.logId;
        return copy;
    }

    // ---------------------------------------------------------------------
    // Telephony cell ID lookup (optional, permission-guarded)
    // ---------------------------------------------------------------------

    @Nullable
    private String readCellIdSafely() {
        if (!hasFineLocationPermission()) {
            return null;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
                != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        try {
            TelephonyManager telephonyManager =
                    (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            if (telephonyManager == null) {
                return null;
            }
            List<CellInfo> cellInfos = telephonyManager.getAllCellInfo();
            if (cellInfos == null || cellInfos.isEmpty()) {
                return null;
            }
            String fallback = null;
            for (CellInfo info : cellInfos) {
                if (info == null) {
                    continue;
                }
                String id = extractCellId(info);
                if (id == null) {
                    continue;
                }
                if (info.isRegistered()) {
                    return id;
                }
                if (fallback == null) {
                    fallback = id;
                }
            }
            return fallback;
        } catch (SecurityException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Nullable
    private String extractCellId(@NonNull CellInfo info) {
        if (info instanceof CellInfoGsm) {
            CellIdentityGsm identity = ((CellInfoGsm) info).getCellIdentity();
            if (identity == null) {
                return null;
            }
            int lac = identity.getLac();
            int cid = identity.getCid();
            if (lac <= 0 || cid <= 0 || lac == Integer.MAX_VALUE || cid == Integer.MAX_VALUE) {
                return null;
            }
            return lac + ":" + cid;
        }
        if (info instanceof CellInfoLte) {
            CellIdentityLte identity = ((CellInfoLte) info).getCellIdentity();
            if (identity == null) {
                return null;
            }
            int tac = identity.getTac();
            int ci = identity.getCi();
            if (tac <= 0 || ci <= 0 || tac == Integer.MAX_VALUE || ci == Integer.MAX_VALUE) {
                return null;
            }
            return tac + ":" + ci;
        }
        if (info instanceof CellInfoWcdma) {
            CellIdentityWcdma identity = ((CellInfoWcdma) info).getCellIdentity();
            if (identity == null) {
                return null;
            }
            int lac = identity.getLac();
            int cid = identity.getCid();
            if (lac <= 0 || cid <= 0 || lac == Integer.MAX_VALUE || cid == Integer.MAX_VALUE) {
                return null;
            }
            return lac + ":" + cid;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && info instanceof CellInfoNr) {
            CellIdentityNr identity = (CellIdentityNr) ((CellInfoNr) info).getCellIdentity();
            if (identity == null) {
                return null;
            }
            long tac = identity.getTac();
            long nci = identity.getNci();
            if (tac <= 0L || nci <= 0L || tac == Long.MAX_VALUE || nci == Long.MAX_VALUE) {
                return null;
            }
            return tac + ":" + nci;
        }
        return null;
    }

    // ---------------------------------------------------------------------
    // Snapshots
    // ---------------------------------------------------------------------

    private void publishSnapshot(boolean finalized) {
        TrafficAndHaltAnalyzer.AnalysisSnapshot analysis =
                analyzer != null ? analyzer.snapshot() : null;
        TripState state = analysis != null ? analysis.state : TripState.MOVING;
        long movingSec = analysis != null ? analysis.totalMovingSec : 0L;
        long dwellSec = analysis != null ? analysis.totalStopDwellSec : 0L;
        long trafficSec = analysis != null ? analysis.totalTrafficDelaySec : 0L;
        long haltDurationSec = analysis != null ? analysis.currentHaltDurationSec : 0L;
        boolean stationaryWarning = analysis != null && analysis.stationaryWarningActive;
        HaltReason activeHaltReason = analysis != null ? analysis.activeHaltReason : HaltReason.NONE;

        boolean tracking = sessionInitialized && !finalized;
        boolean snapshotPaused = tracking && paused;
        double speedKmh = snapshotPaused ? 0.0 : lastReportedSpeedKmh;
        long delaySec = computeAccumulatedDelaySec(movingSec, dwellSec, trafficSec);

        TrackingSessionStore.LiveSnapshot snapshot = new TrackingSessionStore.LiveSnapshot(
                routeId,
                tracking,
                snapshotPaused,
                state,
                speedKmh,
                currentStopIndex,
                delaySec,
                movingSec,
                dwellSec,
                trafficSec,
                haltDurationSec,
                stationaryWarning,
                activeHaltReason,
                lastOffRoute,
                topSpeedKmh,
                totalDistanceMeters / 1000.0,
                tripId,
                finalized,
                System.currentTimeMillis()
        );
        lastSnapshot = snapshot;
        TrackingSessionStore.publish(snapshot);
    }

    private void publishFinalSnapshot(
            long movingSec,
            long dwellSec,
            long trafficSec,
            double avgSpeedKmh,
            double topSpeed) {
        TrackingSessionStore.LiveSnapshot snapshot = new TrackingSessionStore.LiveSnapshot(
                routeId,
                false,
                false,
                TripState.ARRIVED,
                0.0,
                currentStopIndex,
                0L,
                movingSec,
                dwellSec,
                trafficSec,
                0L,
                false,
                HaltReason.NONE,
                false,
                topSpeed,
                totalDistanceMeters / 1000.0,
                tripId,
                true,
                System.currentTimeMillis()
        );
        lastSnapshot = snapshot;
        TrackingSessionStore.publish(snapshot);
    }

    private long computeAccumulatedDelaySec(long movingSec, long dwellSec, long trafficSec) {
        if (mapBaselineDurationSec <= 0L) {
            return Math.max(0L, dwellSec + trafficSec);
        }
        long activeElapsedSec = movingSec + dwellSec + trafficSec;
        double scaledBaselineSec = ServiceClassProfile.of(serviceClass)
                .computeRunningDurationSec(mapBaselineDurationSec);
        double expectedElapsedSec = scaledBaselineSec
                * Math.max(0.0, Math.min(1.0, lastProgressFraction));
        return Math.max(0L, Math.round(activeElapsedSec - expectedElapsedSec));
    }

    private void resetSessionState() {
        sessionGeneration++;
        stopLocationUpdates();
        sessionInitialized = false;
        sessionActive = false;
        paused = false;
        finalizing = false;
        routeId = null;
        tripId = -1L;
        startTimeMillis = 0L;
        mapBaselineDurationSec = 0L;
        routeTitle = "";
        routePolyline = Collections.emptyList();
        stopNodes = new ArrayList<>();
        orderedStops = new ArrayList<>();
        orderedRouteStops = new ArrayList<>();
        expectedDwellSec = new int[0];
        predictedReachMillis = new long[0];
        predictedLeaveMillis = new long[0];
        analyzer = null;
        previousLocation = null;
        lastReportedSpeedKmh = 0.0;
        topSpeedKmh = 0.0;
        totalDistanceMeters = 0.0;
        lastProgressFraction = 0.0;
        lastOffRoute = false;
        insideStopIndex = -1;
        lastReachedStopIndex = -1;
        currentStopIndex = 0;
        lastLeaveMovingSec = 0L;
        lastLeaveTrafficSec = 0L;
        lastObservedHaltAtStop = HaltReason.NONE;
        activeStopLog = null;
        lastSnapshot = null;
    }

    // ---------------------------------------------------------------------
    // Notification
    // ---------------------------------------------------------------------

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null || manager.getNotificationChannel(CHANNEL_ID) != null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_tracking_name),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.notification_channel_tracking_desc));
        channel.setShowBadge(false);
        channel.enableVibration(false);
        channel.setSound(null, null);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        manager.createNotificationChannel(channel);
    }

    @NonNull
    private Notification buildNotification(@Nullable TrackingSessionStore.LiveSnapshot snapshot) {
        TripState state = snapshot != null ? snapshot.tripState : TripState.MOVING;
        boolean isPausedNow = paused;
        String stateLabel = isPausedNow
                ? getString(R.string.notification_tracking_paused)
                : stateLabel(state);
        double speed = snapshot != null ? snapshot.speedKmh : 0.0;
        long moving = snapshot != null ? snapshot.movingSec : 0L;
        long dwell = snapshot != null ? snapshot.dwellSec : 0L;
        long traffic = snapshot != null ? snapshot.trafficSec : 0L;
        String timers = getString(
                R.string.notification_tracking_timers_fmt,
                formatDuration(moving),
                formatDuration(dwell),
                formatDuration(traffic));
        String content = isPausedNow
                ? getString(R.string.notification_tracking_paused_content)
                : getString(R.string.notification_tracking_content_fmt, stateLabel, speed);
        String detail = getString(R.string.notification_tracking_detail_fmt, content, timers);
        String title = (routeTitle != null && !routeTitle.isEmpty())
                ? routeTitle
                : getString(R.string.notification_tracking_title);

        Intent openIntent = new Intent(this, TimelineActivity.class);
        if (routeId != null) {
            openIntent.putExtra(TimelineActivity.EXTRA_ROUTE_ID, routeId);
        }
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPendingIntent = PendingIntent.getActivity(
                this, REQ_CONTENT, openIntent, pendingIntentFlags());

        boolean showResumeAction = isPausedNow;
        Intent toggleIntent = buildPauseResumeIntent(this, !showResumeAction);
        PendingIntent togglePendingIntent = PendingIntent.getService(
                this,
                showResumeAction ? REQ_RESUME : REQ_PAUSE,
                toggleIntent,
                pendingIntentFlags());
        NotificationCompat.Action toggleAction = new NotificationCompat.Action(
                showResumeAction ? R.drawable.ic_notif_play : R.drawable.ic_notif_pause,
                showResumeAction
                        ? getString(R.string.notification_tracking_action_resume)
                        : getString(R.string.notification_tracking_action_pause),
                togglePendingIntent);

        Intent stopIntent = buildStopIntent(this);
        PendingIntent stopPendingIntent = PendingIntent.getService(
                this, REQ_STOP, stopIntent, pendingIntentFlags());
        NotificationCompat.Action stopAction = new NotificationCompat.Action(
                R.drawable.ic_notif_stop,
                getString(R.string.notification_tracking_action_stop),
                stopPendingIntent);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_tracking)
                .setContentTitle(title)
                .setContentText(content)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(detail))
                .setContentIntent(contentPendingIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .addAction(toggleAction)
                .addAction(stopAction);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return builder.build();
    }

    private String stateLabel(@Nullable TripState state) {
        if (state == null) {
            return getString(R.string.notification_tracking_state_moving);
        }
        switch (state) {
            case BOARDING_DWELL:
                return getString(R.string.notification_tracking_state_boarding);
            case TRAFFIC_BLOCK:
                return getString(R.string.notification_tracking_state_traffic);
            case CREEPING_CONGESTION:
                return getString(R.string.notification_tracking_state_creeping);
            case ARRIVED:
                return getString(R.string.notification_tracking_state_arrived);
            case MOVING:
            default:
                return getString(R.string.notification_tracking_state_moving);
        }
    }

    private static String formatDuration(long totalSec) {
        long safeSec = Math.max(0L, totalSec);
        long mins = safeSec / 60L;
        long secs = safeSec % 60L;
        return String.format(Locale.getDefault(), "%02d:%02d", mins, secs);
    }

    private static int pendingIntentFlags() {
        return PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
    }

    private void maybeUpdateNotification() {
        if (!sessionInitialized || destroyed) {
            return;
        }
        long nowElapsed = SystemClock.elapsedRealtime();
        if (nowElapsed - lastNotificationElapsedMillis < NOTIFICATION_THROTTLE_MS) {
            return;
        }
        updateNotification(false);
    }

    private void updateNotification(boolean force) {
        if (!sessionInitialized || destroyed) {
            return;
        }
        long nowElapsed = SystemClock.elapsedRealtime();
        if (!force && nowElapsed - lastNotificationElapsedMillis < NOTIFICATION_THROTTLE_MS) {
            return;
        }
        lastNotificationElapsedMillis = nowElapsed;
        try {
            startForegroundCompat(buildNotification(lastSnapshot));
        } catch (SecurityException ignored) {
            // Foreground promotion was already granted; ignore transient update failures.
        }
    }

    private void startForegroundCompat(@NonNull Notification notification) {
        int serviceType = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                : 0;
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType);
    }

    // ---------------------------------------------------------------------
    // Permission helpers
    // ---------------------------------------------------------------------

    private boolean hasLocationPermission() {
        boolean fine = ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean coarse = ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        return fine || coarse;
    }

    private boolean hasFineLocationPermission() {
        return ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }
}
